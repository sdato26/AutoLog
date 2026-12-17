package com.autolog.app.domain

data class ServiceReminderPreset(
    val code: String,
    val title: String,
    val action: String,
    val interval_km: Long?,
    val interval_months: Long?
)

data class ServiceReminderStatus(
    val id: String,
    val car_id: String,
    val service_record_id: String?,
    val preset_code: String?,
    val action: String,
    val title: String,
    val interval_km: Long?,
    val interval_months: Long?,
    val performed_on: String?,
    val service_mileage: Long?,
    val remaining_km: Long?,
    val remaining_days: Long?,
    val priority: Int,
    val interval_used_percent: Int,
    val status: String,
    val reason: String?,
    val notification_key: String?,
    val notification_pending: Boolean,
    val notifications_enabled: Boolean
)
