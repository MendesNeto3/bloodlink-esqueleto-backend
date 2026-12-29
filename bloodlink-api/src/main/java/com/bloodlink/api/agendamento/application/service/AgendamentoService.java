package com.bloodlink.api.agendamento.application.service;

import com.bloodlink.api.agendamento.adapter.in.web.dto.AgendamentoComDoador;
import com.bloodlink.api.agendamento.application.port.out.AgendamentoRepositoryPort;
import com.bloodlink.api.agendamento.application.port.out.AgendamentoEventosPort;
import com.bloodlink.api.agendamento.application.port.out.AgendamentoEventosPort.DadosAgendamentoEvento;
import com.bloodlink.api.agendamento.application.port.out.CentroConsultaPort;
import com.bloodlink.api.agendamento.application.usecase.AgendamentoUseCase;
import com.bloodlink.api.agendamento.domain.*;
import com.bloodlink.api.agendamento.domain.enums.OrigemAgendamento;
import com.bloodlink.api.agendamento.domain.enums.StatusAgendamento;
import com.bloodlink.api.doador.adapter.out.persistence.DoacaoRepositoryPort;
import com.bloodlink.api.doador.adapter.out.persistence.ImpedimentoRepositoryPort;
import com.bloodlink.api.doador.application.port.in.DoacaoUseCase;
import com.bloodlink.api.doador.application.port.in.DoadorRepositoryPort;
import com.bloodlink.api.doador.application.port.out.Impedimento;
import com.bloodlink.api.doador.application.port.out.RegistrarDoacaoComando;
import com.bloodlink.api.doador.application.port.out.ResultadoElegibilidade;
import com.bloodlink.api.doador.application.service.AvaliadorElegibilidade;
import com.bloodlink.api.doador.doadorException.OperacaoDoadorException;
import com.bloodlink.api.doador.domain.Doador;
import com.bloodlink.api.doador.domain.StatusElegibilidade;
import com.bloodlink.common.log.MascaraLog;
import com.bloodlink.auth.shared.exceptions.ConflitoException;
import com.bloodlink.auth.shared.exceptions.RecursoNaoEncontradoException;
import com.bloodlink.auth.shared.exceptions.RegraDeNegocioException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class AgendamentoService implements AgendamentoUseCase {

    private static final Logger log = LoggerFactory.getLogger(AgendamentoService.class);
    private static final DateTimeFormatter DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int OBSERVACAO_MAXIMA = 500;
    private static final int MOTIVO_MAXIMO = 300;
    private static final int LIMITE_MAXIMO = 200;
    private static final int VOLUME_MINIMO_ML = 300;
    private static final int VOLUME_MAXIMO_ML = 600;

    private final AgendamentoRepositoryPort agendamentos;
    private final DoadorRepositoryPort doadores;
    private final DoacaoRepositoryPort doacoes;
    private final ImpedimentoRepositoryPort impedimentos;
    private final DoacaoUseCase doacaoUseCase;
    private final AvaliadorElegibilidade avaliador;
    private final ConfiguracaoAgendamento configuracao;
    private final AgendamentoEventosPort eventos;
    private final CentroConsultaPort centros;
    private final Clock clock;

    public AgendamentoService(AgendamentoRepositoryPort agendamentos,
                              DoadorRepositoryPort doadores,
                              DoacaoRepositoryPort doacoes,
                              ImpedimentoRepositoryPort impedimentos,
                              DoacaoUseCase doacaoUseCase,
                              AvaliadorElegibilidade avaliador,
                              ConfiguracaoAgendamento configuracao,
                              AgendamentoEventosPort eventos,
                              CentroConsultaPort centros,
                              Clock clock) {
        this.agendamentos = agendamentos;
        this.doadores = doadores;
        this.doacoes = doacoes;
        this.impedimentos = impedimentos;
        this.doacaoUseCase = doacaoUseCase;
        this.avaliador = avaliador;
        this.configuracao = configuracao;
        this.eventos = eventos;
        this.centros = centros;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Agendamento solicitar(SolicitarAgendamentoComando comando) {
        if (comando == null || comando.doadorId() == null) {
            throw new IllegalArgumentException("O id do doador é obrigatório");
        }
        if (comando.solicitadoPor() == null || comando.origem() == null) {
            throw new IllegalArgumentException("Não foi possível identificar quem solicitou o agendamento");
        }
        if (comando.data() == null) {
            throw new IllegalArgumentException("A data do agendamento é obrigatória");
        }
        if (comando.hora() == null) {
            throw new IllegalArgumentException("O horário do agendamento é obrigatório");
        }
        LocalTime hora = comando.hora().truncatedTo(ChronoUnit.MINUTES);
        String observacao = texto(comando.observacao(), OBSERVACAO_MAXIMA, "A observação");
        if (comando.origem() == OrigemAgendamento.EQUIPE) {
            configuracao.validarDataParaEquipe(comando.data());
        } else {
            configuracao.validarData(comando.data());
        }
        if (!configuracao.atende(comando.data())) {
            throw new IllegalArgumentException("O hemocentro não atende neste dia da semana");
        }
        if (!configuracao.horarios().contains(hora)) {
            throw new IllegalArgumentException("Horário fora da grade de atendimento");
        }

        return executar("solicitar o agendamento", comando.doadorId(), () -> {
            Doador doador = doadores.buscarPorId(comando.doadorId())
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Doador", comando.doadorId()));
            if (!doador.ativo()) {
                throw new ConflitoException("Doador inativo não pode ter agendamento");
            }
            // serializa a disputa pelas vagas do horário; o índice único do banco já protege o "1 ativo por doador"
            agendamentos.travarHorario(comando.data(), hora);
            if (agendamentos.buscarAtivoDoDoador(comando.doadorId()).isPresent()) {
                throw new ConflitoException("Este doador já tem um agendamento ativo");
            }

            List<LocalDate> datas = doacoes.datasPorDoadores(List.of(comando.doadorId()))
                    .getOrDefault(comando.doadorId(), List.of());
            List<Impedimento> imps = impedimentos.naoEncerradosPorDoadores(List.of(comando.doadorId()))
                    .getOrDefault(comando.doadorId(), List.of());
            ResultadoElegibilidade resultado = avaliador.avaliarEm(doador, datas, imps, comando.data());
            if (resultado.status() != StatusElegibilidade.ELEGIVEL) {
                throw new RegraDeNegocioException(mensagemInelegivel(resultado));
            }
            if (agendamentos.contarAtivosNoHorario(comando.data(), hora) >= configuracao.vagasPorHorario()) {
                throw new ConflitoException("Este horário não tem mais vagas");
            }

            Agendamento salvo = agendamentos.salvar(Agendamento.novo(
                    comando.doadorId(), comando.data(), hora, comando.origem(),
                    observacao, comando.solicitadoPor(), clock.instant()));
            log.info("Agendamento {} solicitado para o doador {}", salvo.id(), comando.doadorId());
            return salvo;
        });
    }

    @Override
    public List<Agendamento> listarDoDoador(UUID doadorId) {
        exigir(doadorId, "O id do doador é obrigatório");
        return executar("consultar os agendamentos", doadorId, () -> agendamentos.listarPorDoador(doadorId));
    }

    @Override
    public Optional<Agendamento> ativoDoDoador(UUID doadorId) {
        exigir(doadorId, "O id do doador é obrigatório");
        return executar("consultar o agendamento ativo", doadorId, () -> agendamentos.buscarAtivoDoDoador(doadorId));
    }

    @Override
    @Transactional
    public Agendamento cancelarDoDoador(UUID doadorId, UUID agendamentoId, String motivo) {
        exigir(doadorId, "O id do doador é obrigatório");
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        String motivoValidado = texto(motivo, MOTIVO_MAXIMO, "O motivo");
        return executar("cancelar o agendamento", agendamentoId, () -> {
            Agendamento atual = agendamentos.buscarParaAtualizar(agendamentoId)
                    .filter(a -> a.doadorId().equals(doadorId))
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));
            Agendamento cancelado = agendamentos.salvar(atual.cancelar(motivoValidado, clock.instant()));
            log.info("Agendamento {} cancelado pelo doador", cancelado.id());
            return cancelado;
        });
    }

    @Override
    public Agendamento buscar(UUID agendamentoId) {
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        return executar("consultar o agendamento", agendamentoId, () -> buscarOuFalhar(agendamentoId));
    }

    @Override
    public List<Agendamento> listar(FiltroAgendamento filtro, int limite) {
        if (filtro == null) {
            throw new IllegalArgumentException("O filtro é obrigatório");
        }
        if (filtro.de() != null && filtro.ate() != null && filtro.de().isAfter(filtro.ate())) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da final");
        }
        if (limite < 1 || limite > LIMITE_MAXIMO) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e " + LIMITE_MAXIMO);
        }
        return executar("listar os agendamentos", null, () -> agendamentos.listar(filtro, limite));
    }

    @Override
    @Transactional
    public Agendamento confirmar(UUID agendamentoId) {
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        return executar("confirmar o agendamento", agendamentoId, () -> {
            Agendamento confirmado = agendamentos.salvar(buscarParaAtualizarOuFalhar(agendamentoId).confirmar(clock.instant()));
            log.info("Agendamento {} confirmado", confirmado.id());
            avisarConfirmacao(confirmado);
            return confirmado;
        });
    }

    /** Aviso por e-mail é complementar: qualquer falha aqui não pode desfazer a confirmação já gravada. */
    private void avisarConfirmacao(Agendamento confirmado) {
        aposCommit(() -> enviarAvisoConfirmacao(confirmado));
    }

    /** O aviso só sai depois que a confirmação foi gravada de fato; fora de transação, roda na hora. */
    private static void aposCommit(Runnable acao) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    acao.run();
                }
            });
        } else {
            acao.run();
        }
    }

    private void enviarAvisoConfirmacao(Agendamento confirmado) {
        try {
            Doador doador = doadores.buscarPorId(confirmado.doadorId()).orElse(null);
            if (doador == null || doador.email() == null || doador.email().isBlank()) {
                log.info("Agendamento {} confirmado sem e-mail do doador: aviso não enviado", confirmado.id());
                return;
            }
            eventos.confirmado(new DadosAgendamentoEvento(confirmado.id(), doador.id(), doador.nome(), doador.email(),
                    centros.nomeDoCentroAtual(), LocalDateTime.of(confirmado.date(), confirmado.hora())));
        } catch (RuntimeException e) {
            log.warn("Aviso de confirmação do agendamento {} não enviado - causa: {}", confirmado.id(), MascaraLog.causa(e));
        }
    }

    @Override
    @Transactional
    public Agendamento cancelarPelaEquipe(UUID agendamentoId, String motivo) {
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        String motivoValidado = texto(motivo, MOTIVO_MAXIMO, "O motivo");
        return executar("cancelar o agendamento", agendamentoId, () -> {
            Agendamento cancelado = agendamentos.salvar(
                    buscarParaAtualizarOuFalhar(agendamentoId).cancelar(motivoValidado, clock.instant()));
            log.info("Agendamento {} cancelado pela equipe", cancelado.id());
            return cancelado;
        });
    }

    /**
     * Registra a doação (hoje) e conclui o agendamento. Tudo na mesma transação: se a doação for
     * recusada (inelegível, por exemplo), o agendamento continua como estava.
     */
    @Override
    @Transactional
    public Agendamento concluir(UUID agendamentoId, int volumeMl, UUID registradoPor) {
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        exigir(registradoPor, "Não foi possível identificar quem registrou a doação");
        return executar("concluir o agendamento", agendamentoId, () -> {
            Agendamento atual = buscarParaAtualizarOuFalhar(agendamentoId);
            LocalDate hoje = LocalDate.now(clock);
            exigirConfirmadoNoDia(atual, hoje, "concluir");
            if (volumeMl < VOLUME_MINIMO_ML || volumeMl > VOLUME_MAXIMO_ML) {
                throw new RegraDeNegocioException("O volume da doação deve estar entre "
                        + VOLUME_MINIMO_ML + " e " + VOLUME_MAXIMO_ML + " mL");
            }
            var doacao = doacaoUseCase.registrar(
                    new RegistrarDoacaoComando(atual.doadorId(), hoje, volumeMl, registradoPor));
            Agendamento concluido = agendamentos.salvar(atual.concluir(doacao.id(), clock.instant()));
            log.info("Agendamento {} concluído com a doação {}", concluido.id(), doacao.id());
            return concluido;
        });
    }

    @Override
    @Transactional
    public Agendamento registrarFalta(UUID agendamentoId) {
        exigir(agendamentoId, "O id do agendamento é obrigatório");
        return executar("registrar a falta", agendamentoId, () -> {
            Agendamento atual = buscarParaAtualizarOuFalhar(agendamentoId);
            exigirConfirmadoNoDia(atual, LocalDate.now(clock), "registrar falta de");
            Agendamento faltou = agendamentos.salvar(atual.registrarFalta(clock.instant()));
            log.info("Falta registrada no agendamento {}", faltou.id());
            return faltou;
        });
    }

    @Override
    public List<AgendamentoComDoador> listarAgenda(FiltroAgendamento filtro, int limite) {
        List<Agendamento> lista = listar(filtro, limite);
        if (lista.isEmpty()) {
            return List.of();
        }
        return executar("montar a agenda", null, () -> {
            Set<UUID> ids = lista.stream().map(Agendamento::doadorId).collect(Collectors.toSet());
            Map<UUID, Doador> porId = doadores.buscarPorIds(ids);
            return lista.stream().map(a -> {
                Doador d = porId.get(a.doadorId());
                return new AgendamentoComDoador(a,
                        d == null ? null : d.nome(),
                        d == null ? null : d.telefone(),
                        d == null || d.tipoSanguineo() == null ? null : d.tipoSanguineo().toString());
            }).toList();
        });
    }

    private Agendamento buscarParaAtualizarOuFalhar(UUID agendamentoId) {
        return agendamentos.buscarParaAtualizar(agendamentoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));
    }

    private Agendamento buscarOuFalhar(UUID agendamentoId) {
        return agendamentos.buscarPorId(agendamentoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Agendamento", agendamentoId));
    }

    private static void exigirConfirmadoNoDia(Agendamento agendamento, LocalDate hoje, String acao) {
        if (agendamento.status() != StatusAgendamento.CONFIRMADO) {
            throw new ConflitoException("Só é possível " + acao + " um agendamento confirmado");
        }
        if (agendamento.date().isAfter(hoje)) {
            throw new RegraDeNegocioException("Só é possível " + acao
                    + " o agendamento a partir do dia " + agendamento.date().format(DATA_BR));
        }
    }

    private <T> T executar(String operacao, UUID referencia, Supplier<T> acao) {
        try {
            return acao.get();
        } catch (RecursoNaoEncontradoException | ConflitoException | RegraDeNegocioException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Falha ao {} (ref {}) - causa: {}", operacao, referencia, MascaraLog.causa(e));
            log.debug("Detalhe da falha", e);
            throw new OperacaoDoadorException(operacao);
        }
    }

    private static void exigir(Object valor, String mensagem) {
        if (valor == null) {
            throw new IllegalArgumentException(mensagem);
        }
    }

    private static String texto(String valor, int maximo, String campo) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String limpo = valor.trim();
        if (limpo.length() > maximo) {
            throw new IllegalArgumentException(campo + " excede o tamanho máximo de " + maximo + " caracteres");
        }
        return limpo;
    }

    private static String mensagemInelegivel(ResultadoElegibilidade resultado) {
        if (resultado.status() == StatusElegibilidade.AGUARDANDO && resultado.elegivelEm() != null) {
            return "O doador só poderá doar a partir de " + resultado.elegivelEm().format(DATA_BR);
        }
        return "O doador não está elegível para doar na data escolhida";
    }
}