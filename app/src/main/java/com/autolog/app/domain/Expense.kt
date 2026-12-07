package com.autolog.app.domain

data class Expense(
    val id: String,
    val carId: String,
    val category: String,
    val description: String?,
    val amountMinor: Long,
    val spentOn: String,
    val mileage: Int?
)
