package com.autolog.app.domain

data class MileageRecord(
    val id: String,
    val carId: String,
    val mileage: Int,
    val recordedOn: String
)
