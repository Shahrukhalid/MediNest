package com.medinest.professional.core.model

import java.time.DateTimeException
import java.time.ZoneId

object Validators {
    private val USERNAME = Regex("^[a-z0-9._-]{3,32}$")
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private val PHONE = Regex("^[+0-9 ()-]{6,20}$")

    fun normalizeUsername(raw: String) = raw.trim().lowercase()

    fun requireName(field: String, value: String): String {
        val v = value.trim()
        if (v.isEmpty()) throw ValidationException(field, "Required")
        if (v.length > 100) throw ValidationException(field, "Must be 100 characters or fewer")
        return v
    }

    fun requireUsername(raw: String): String {
        val u = normalizeUsername(raw)
        if (!USERNAME.matches(u)) throw ValidationException("username", "3–32 characters: letters, digits, . _ -")
        return u
    }

    fun requirePassword(password: String) {
        if (password.length < 8) throw ValidationException("password", "At least 8 characters")
        if (password.length > 128) throw ValidationException("password", "At most 128 characters")
        if (!password.any { it.isLetter() } || !password.any { it.isDigit() }) {
            throw ValidationException("password", "Use letters and at least one digit")
        }
    }

    fun optionalEmail(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (!EMAIL.matches(it)) throw ValidationException("email", "Invalid email address")
    }

    fun optionalPhone(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (!PHONE.matches(it)) throw ValidationException("phone", "Invalid phone number")
    }

    fun requireTimezone(value: String): String = try {
        ZoneId.of(value.trim()).id
    } catch (e: DateTimeException) {
        throw ValidationException("timezone", "Unknown timezone")
    }

    fun optionalText(value: String?, max: Int = 500): String? = value?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (it.length > max) throw ValidationException("text", "Must be $max characters or fewer")
    }
}
