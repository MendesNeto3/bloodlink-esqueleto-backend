package com.bloodlink.auth.shared.EmailAdapter;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnvioEmailAdaptersTest {

    @Mock
    private JavaMailSender mailSender;

    private final Instant expira = Instant.parse("2026-12-20T15:00:00Z");

    @Test
    @DisplayName("ativação: link com /ativar e token codificado, nome escapado e assunto sem acento")
    void ativacao() {
        EmailTransacional email = mock(EmailTransacional.class);
        EnvioAtivacaoEmailAdapter adapter = new EnvioAtivacaoEmailAdapter(email, "http://localhost:4200/");

        adapter.enviar("doador@exemplo.com", "<b>Maria</b>", "a+b/c=", expira);

        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(email).enviar(org.mockito.ArgumentMatchers.eq("doador@exemplo.com"),
                org.mockito.ArgumentMatchers.eq("Ative sua conta no Bloodlink"), html.capture());
        assertThat(html.getValue())
                .contains("http://localhost:4200/ativar?token=a%2Bb%2Fc%3D")
                .contains("&lt;b&gt;Maria&lt;/b&gt;")
                .doesNotContain("<b>Maria</b>")
                .contains("20/12/2026 às 12:00");
    }

    @Test
    @DisplayName("redefinição: link com /redefinir-senha")
    void redefinicao() {
        EmailTransacional email = mock(EmailTransacional.class);
        EnvioRedefinicaoSenhaEmailAdapter adapter = new EnvioRedefinicaoSenhaEmailAdapter(email, "https://app.exemplo.com.br");

        adapter.enviar("doador@exemplo.com", "Maria", "tok123", expira);

        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(email).enviar(org.mockito.ArgumentMatchers.eq("doador@exemplo.com"),
                org.mockito.ArgumentMatchers.eq("Redefinicao de senha do Bloodlink"), html.capture());
        assertThat(html.getValue()).contains("https://app.exemplo.com.br/redefinir-senha?token=tok123");
    }

    @Test
    @DisplayName("monta a mensagem com remetente, destinatário e assunto e a entrega ao JavaMailSender")
    void enviaMensagem() throws Exception {
        MimeMessage mensagem = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(mensagem);
        EmailTransacional email = new EmailTransacional(mailSender, "contato@bloodlink.app");

        email.enviar("doador@exemplo.com", "Assunto", "<p>oi</p>");

        verify(mailSender).send(mensagem);
        assertThat(mensagem.getSubject()).isEqualTo("Assunto");
        assertThat(((InternetAddress) mensagem.getFrom()[0]).getAddress()).isEqualTo("contato@bloodlink.app");
        assertThat(((InternetAddress) mensagem.getAllRecipients()[0]).getAddress()).isEqualTo("doador@exemplo.com");
    }

    @Test
    @DisplayName("falha do SMTP vira IllegalStateException sem o endereço na mensagem")
    void falhaSmtp() {
        MimeMessage mensagem = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(mensagem);
        doThrow(new MailSendException("smtp fora do ar para doador@exemplo.com")).when(mailSender).send(any(MimeMessage.class));
        EmailTransacional email = new EmailTransacional(mailSender, "contato@bloodlink.app");

        assertThatThrownBy(() -> email.enviar("doador@exemplo.com", "Assunto", "<p>oi</p>"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("doador@exemplo.com");
    }
}
