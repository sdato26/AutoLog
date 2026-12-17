package com.autolog.app.domain

data class Car(
    val id: String,
    val vin: String?,
    val brand: String,
    val model: String,
    val year: Int,
    val licensePlate: String?,
    val currentMileage: Int
)