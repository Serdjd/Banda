package com.treintaytres.shared.service

import com.treintaytres.auth.configs.AppConfigs
import com.treintaytres.rehearsal.dtos.data.InvitationData
import org.springframework.beans.factory.annotation.Value
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Service
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine

@Service
class MailServiceImpl(
    private val javaMailSender: JavaMailSender,
    @param:Value("\${spring.mail.from}") private val from: String,
    private val templateEngine: SpringTemplateEngine,
    private val appConfigs: AppConfigs
) : MailService {

    override suspend fun massiveSend(
        emails: List<String>,
        subject: String,
        text: String,
    ) {

        val message = javaMailSender.createMimeMessage()

        val helper = MimeMessageHelper(message)
        helper.setTo("undisclosed-recipients:;")
        helper.setFrom(this@MailServiceImpl.from)
        helper.setBcc(emails.toTypedArray())
        helper.setSubject(subject)
        helper.setText(text)

        javaMailSender.send(message)
    }

    override suspend fun send(
        email: String,
        subject: String,
        text: String,
    ) {

        val message = javaMailSender.createMimeMessage()

        val helper = MimeMessageHelper(message)
        helper.setTo(email)
        helper.setFrom(this@MailServiceImpl.from)
        helper.setSubject(subject)
        helper.setText(text)

        javaMailSender.send(message)
    }

    private suspend fun sendHtml(email: String, subject: String, html: String) {
        val message = javaMailSender.createMimeMessage()
        val helper = MimeMessageHelper(message, "UTF-8")
        helper.setTo(email)
        helper.setFrom(this@MailServiceImpl.from)
        helper.setSubject(subject)
        helper.setText(html, true)
        message.setHeader("Content-Type", "text/html; charset=UTF-8")
        javaMailSender.send(message)
    }

    override suspend fun sendInvitation(
        invitationData: InvitationData,
    ) {
        val context = Context().apply {
            with(invitationData) {
                setVariable("inviterName", inviterName)
                setVariable("inviterAcronym", inviterAcronym)
                setVariable(
                    "registrationUrl",
                    "${appConfigs.web.base}${appConfigs.web.registry}$token"
                )
            }
        }
        val body = templateEngine.process(appConfigs.mails.invitation.code, context)

        sendHtml(invitationData.inviteeMail, appConfigs.mails.invitation.subject, body)
    }

}
