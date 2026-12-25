package com.gckplays.launcher.core

/** Mesmo formato de CodeGenerator no app de Windows: GCK-XXXX-XXX, sem 0/O e 1/I. */
object CodeFormat {
    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val PREFIX = "GCK"
    private const val BODY = 7

    /** Aceita minúsculas, espaços, hífens ausentes e o prefixo omitido. Nulo quando não é um código. */
    fun normalize(input: String): String? {
        var raw = input.uppercase().filter { it != '-' && !it.isWhitespace() }
        if (raw.length == PREFIX.length + BODY && raw.startsWith(PREFIX)) raw = raw.drop(PREFIX.length)
        if (raw.length != BODY || raw.any { it !in ALPHABET }) return null
        return "$PREFIX-${raw.take(4)}-${raw.drop(4)}"
    }
}
