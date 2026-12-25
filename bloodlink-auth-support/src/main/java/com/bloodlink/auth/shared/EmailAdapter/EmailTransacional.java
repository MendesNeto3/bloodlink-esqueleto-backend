package com.bloodlink.auth.shared.EmailAdapter;

import com.bloodlink.common.log.MascaraLog;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** Monta e envia os e-mails da conta (ativação e redefinição de senha). Só existe com bloodlink.mail.habilitado=true. */
@Component
@ConditionalOnProperty(name = "bloodlink.mail.habilitado", havingValue = "true")
public class EmailTransacional {

    private static final Logger log = LoggerFactory.getLogger(EmailTransacional.class);

    private final JavaMailSender mailSender;
    private final String remetente;

    public EmailTransacional(JavaMailSender mailSender,
                             @Value("${bloodlink.mail.remetente:nao-responder@bloodlink.local}") String remetente) {
        this.mailSender = mailSender;
        this.remetente = remetente;
    }

    /** O endereço do destinatário e o link nunca vão para o log nem para a mensagem da exceção. */
    public void enviar(String para, String assunto, String html) {
        MimeMessage mensagem = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mensagem, "UTF-8");
            helper.setFrom(remetente);
            helper.setTo(para);
            helper.setSubject(assunto);
            helper.setText(html, true);
        } catch (MessagingException e) {
            // normalmente é o remetente (BLOODLINK_MAIL_REMETENTE) ou o destinatário com formato inválido
            log.error("Falha ao montar o e-mail da conta (remetente ou destinatário inválido) - causa: {}",
                    MascaraLog.causa(e));
            throw new IllegalStateException("Falha ao montar o e-mail da conta");
        }
        try {
            mailSender.send(mensagem);
        } catch (MailException e) {
            log.error("Falha ao enviar o e-mail da conta - causa: {}{}", MascaraLog.causa(e), respostaDoServidor(e));
            log.debug("Detalhe da falha", e);
            throw new IllegalStateException("Falha ao enviar o e-mail da conta");
        }
    }

    /**
     * Resposta do servidor SMTP quando ele recusa o login (ex.: "534-5.7.9 Application-specific password required").
     * É texto do provedor, sem o endereço nem a senha; ajuda a distinguir senha errada de senha de app exigida.
     */
    private static String respostaDoServidor(MailException e) {
        Throwable raiz = e;
        while (raiz.getCause() != null && raiz.getCause() != raiz) {
            raiz = raiz.getCause();
        }
        if (!(raiz instanceof jakarta.mail.AuthenticationFailedException) || raiz.getMessage() == null) {
            return "";
        }
        String texto = raiz.getMessage().replaceAll("[\\r\\n]+", " ").replaceAll("\\S+@\\S+", "<e-mail>").trim();
        return " | resposta do servidor: " + (texto.length() > 200 ? texto.substring(0, 200) : texto);
    }

    /** Página simples em HTML: saudação, texto, botão com o link e o link por extenso como alternativa. */
    public static String pagina(String nome, String texto, String rotuloBotao, String link, String validade) {
        String saudacao = nome != null && !nome.isBlank() ? HtmlUtils.htmlEscape(nome.trim()) : "tudo bem";
        String href = HtmlUtils.htmlEscape(link);
        return """
                <div style="font-family: Arial, Helvetica, sans-serif; color: #1c1b2b; max-width: 520px; margin: 0 auto;">
                  <h2 style="color: #790e18; margin-bottom: 4px;">Bloodlink</h2>
                  <p>Olá, %s!</p>
                  <p>%s</p>
                  <p style="margin: 28px 0;">
                    <a href="%s" style="background: #790e18; color: #ffffff; padding: 12px 22px; text-decoration: none; font-weight: bold;">%s</a>
                  </p>
                  <p style="font-size: 13px; color: #55515a;">Se o botão não abrir, copie e cole este endereço no navegador:<br>%s</p>
                  <p style="font-size: 13px; color: #55515a;">Este link vale até %s. Se você não pediu isso, ignore este e-mail.</p>
                </div>
                """.formatted(saudacao, texto, href, rotuloBotao, href, validade);
    }
}
