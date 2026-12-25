package com.gckplays.launcher.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/**
 * O servidor assina o manifesto com o SHA-256 do JSON compacto que o System.Text.Json do .NET escreve.
 * Aqui o mesmo texto é refeito byte a byte: ordem dos campos recebida e os escapes padrão do .NET.
 */
object ManifestHash {
    fun of(manifest: JsonElement): String = sha256(buildString { write(manifest) }.toByteArray())

    private fun StringBuilder.write(element: JsonElement) {
        when (element) {
            JsonNull -> append("null")
            is JsonPrimitive -> if (element.isString) quote(element.content) else append(element.content)
            is JsonArray -> {
                append('[')
                element.forEachIndexed { i, item -> if (i > 0) append(','); write(item) }
                append(']')
            }
            is JsonObject -> {
                append('{')
                element.entries.forEachIndexed { i, (key, value) ->
                    if (i > 0) append(',')
                    quote(key)
                    append(':')
                    // O .NET escreve datas sem passar pelos escapes, então o + do fuso fica como está.
                    if (key == "createdAt" && value is JsonPrimitive) append('"').append(value.content).append('"') else write(value)
                }
                append('}')
            }
        }
    }

    private fun StringBuilder.quote(text: String) {
        append('"')
        for (c in text) when {
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c == '\b' -> append("\\b")
            c == '\u000C' -> append("\\f")
            c < ' ' || c > '~' || c in "\"&'+<>`" -> append("\\u%04X".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
