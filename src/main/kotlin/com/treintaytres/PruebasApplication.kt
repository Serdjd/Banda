package com.treintaytres

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class PruebasApplication

fun main(args: Array<String>) {
    runApplication<PruebasApplication>(*args)
}