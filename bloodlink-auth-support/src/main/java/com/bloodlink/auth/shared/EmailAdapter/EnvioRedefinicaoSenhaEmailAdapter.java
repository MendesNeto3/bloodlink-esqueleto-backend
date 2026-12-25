package com.bloodlink.auth.shared.EmailAdapter;

import com.bloodlink.auth.usuario.application.out.EnvioRedefinicaoSenhaPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Envia por e-mail o link de redefinição de senha (rota /redefinir-senha do front). */
@Component
@ConditionalOnProperty(name = "bloodlink.mail.habilitado", havingValue = "true")
public class EnvioRedefinicaoSenhaEmailAdapter implements EnvioRedefinicaoSenhaPort {

    private static final Logger log = LoggerFactory.getLogger(EnvioRedefinicaoSenhaEmailAdapter.class);
    private static final DateTimeFormatter VALIDADE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(ZoneId.of("America/Sao_Paulo"));

    private final EmailTransacional email;
    private final String urlFront;

    public EnvioRedefinicaoSenhaEmailAdapter(EmailTransacional email,
                                             @Value("${bloodlink.front.url:http://localhost:4200}") String urlFront) {
        this.email = email;
        this.urlFront = urlFront.replaceAll("/+$", "");
    }

    @Override
    public void enviar(String destino, String nome, String token, Instant expiraEm) {
        String link = urlFront + "/redefinir-senha?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        String html = EmailTransacional.pagina(nome,
                "Recebemos um pedido para redefinir a sua senha. Use o botão abaixo para criar uma nova.",
                "Redefinir minha senha", link, VALIDADE.format(expiraEm));
        email.enviar(destino, "Redefinicao de senha do Bloodlink", html);
        log.info("E-mail de redefinição de senha enviado");
    }
}
