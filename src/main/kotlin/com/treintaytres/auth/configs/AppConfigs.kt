package com.treintaytres.auth.configs

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.PropertySource
import org.springframework.context.annotation.PropertySources

@ConfigurationProperties(prefix = "spring.app")
data class AppConfigs(
    val web: WebConfig = WebConfig(),
    val mails: MailConfig = MailConfig()
)

data class WebConfig(val base: String = "", val registry: String = "")
data class MailConfig(val invitation: MailTemplate = MailTemplate())
data class MailTemplate(
    val code: String = "",
    val subject: String = "",
)