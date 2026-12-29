package com.bloodlink.api.doador.adapter.in.web.dto;

import com.bloodlink.api.doador.application.port.out.AtualizarPerfilDoadorCommand;

import java.math.BigDecimal;
import java.util.UUID;

public record AtualizarMeuPerfilRequest(String telefone, String cidade, String uf, BigDecimal pesoKg,
                                        String cep, String logradouro, String numero, String complemento,
                                        String bairro) {

    public AtualizarPerfilDoadorCommand paraComando(UUID doadorId) {
        return new AtualizarPerfilDoadorCommand(doadorId, telefone, cidade, uf, pesoKg, cep, logradouro, numero,
                complemento, bairro);
    }

    @Override
    public String toString() {
        return "AtualizarMeuPerfilRequest[...]";
    }
}
