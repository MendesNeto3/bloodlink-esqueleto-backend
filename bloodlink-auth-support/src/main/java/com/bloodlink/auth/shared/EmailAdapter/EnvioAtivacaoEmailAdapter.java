package com.bloodlink.auth.shared.EmailAdapter;

import com.bloodlink.auth.usuario.application.out.EnvioAtivacaoPort;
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

/** Envia por e-mail o link de ativação da conta (rota /ativar do front). */
@Component
@ConditionalOnProperty(name = "bloodlink.mail.habilitado", havingValue = "true")
public class EnvioAtivacaoEmailAdapter implements EnvioAtivacaoPort {

    private static final Logger log = LoggerFactory.getLogger(EnvioAtivacaoEmailAdapter.class);
    private static final DateTimeFormatter VALIDADE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(ZoneId.of("America/Sao_Paulo"));

    private final EmailTransacional email;
    private final String urlFront;

    public EnvioAtivacaoEmailAdapter(EmailTransacional email,
                                     @Value("${bloodlink.front.url:http://localhost:4200}") String urlFront) {
        this.email = email;
        this.urlFront = urlFront.replaceAll("/+$", "");
    }

    @Override
    public void enviar(String destino, String nome, String token, Instant expiraEm) {
        String link = urlFront + "/ativar?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        String html = EmailTransacional.pagina(nome,
                "Recebemos o seu cadastro como doador. Para criar a sua senha e ativar a conta, use o botão abaixo.",
                "Ativar minha conta", link, VALIDADE.format(expiraEm));
        email.enviar(destino, "Ative sua conta no Bloodlink", html);
        log.info("E-mail de ativação de conta enviado");
    }
}
