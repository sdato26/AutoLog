package com.autolog.app.domain

data class ServiceRecord(
    val id: String,
    val carId: String,
    val title: String,
    val description: String?,
    val performedOn: String,
    val mileage: Int,
    val costMinor: Long?
)
