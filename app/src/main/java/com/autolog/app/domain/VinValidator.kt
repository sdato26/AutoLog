package com.autolog.app.domain

enum class VinFormatError {
    EMPTY,
    WRONG_LENGTH,
    INVALID_CHARACTERS
}

object VinValidator {

    private val allowedChars = ('A'..'H') + ('J'..'N') + 'P' + ('R'..'Z') + ('0'..'9')

    fun normalize(raw: String): String = raw.trim().uppercase()

    fun validate(vin: String): VinFormatError? = when {
        vin.isEmpty() -> VinFormatError.EMPTY
        vin.length != 17 -> VinFormatError.WRONG_LENGTH
        vin.any { it !in allowedChars } -> VinFormatError.INVALID_CHARACTERS
        else -> null
    }
}