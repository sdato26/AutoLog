package com.autolog.app.domain

data class Document(
    val id: String,
    val carId: String,
    val name: String,
    val originalFilename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val status: String
)
