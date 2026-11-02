package com.treintaytres.shared.service

import com.treintaytres.auth.configs.AppConfigs
import com.treintaytres.auth.configs.MailConfig
import com.treintaytres.auth.configs.MailTemplate
import com.treintaytres.auth.configs.WebConfig
import com.treintaytres.rehearsal.dtos.data.InvitationData
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.mail.javamail.JavaMailSender
import org.thymeleaf.context.IContext
import org.thymeleaf.spring6.SpringTemplateEngine

class InvitationMailTemplateTest {
    @Test
    fun `invitation link context variable matches the template and configured URL`() = runBlocking {
        val mailSender = Mockito.mock(JavaMailSender::class.java)
        val message = MimeMessage(Session.getInstance(Properties()))
        Mockito.`when`(mailSender.createMimeMessage()).thenReturn(message)
        val templateEngine = Mockito.mock(SpringTemplateEngine::class.java)
        Mockito.`when`(
            templateEngine.process(Mockito.eq("invite"), Mockito.any(IContext::class.java))
        ).thenReturn("rendered invitation")
        val appConfigs = AppConfigs(
            web = WebConfig(base = "https://band.example/", registry = "es/registry?token="),
            mails = MailConfig(invitation = MailTemplate(code = "invite", subject = "Invitation"))
        )
        val service = MailServiceImpl(mailSender, "noreply@band.example", templateEngine, appConfigs)

        service.sendInvitation(InvitationData("invitee@example.test", "Inviter", "I", "one-time-token"))

        val contextCaptor = ArgumentCaptor.forClass(IContext::class.java)
        Mockito.verify(templateEngine).process(Mockito.eq("invite"), contextCaptor.capture())
        assertEquals(
            "https://band.example/es/registry?token=one-time-token",
            contextCaptor.value.getVariable("registrationUrl")
        )
        val template = Files.readString(Path.of("src/main/resources/templates/emails/invitation.html"))
        assertTrue(template.contains("th:href=\"\${registrationUrl}\""))
        assertTrue(message.contentType.startsWith("text/html"), message.contentType)
        Mockito.verify(mailSender).send(message)
    }
}
