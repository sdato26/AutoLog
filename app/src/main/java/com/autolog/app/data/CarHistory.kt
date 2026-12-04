package com.autolog.app.data

import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal const val HISTORY_PAGE_SIZE = 50

@Serializable
internal data class HistoryEvent(
    val id: String,
    @SerialName("event_type") val type: String,
    @SerialName("event_date") val date: String,
    val mileage: Int? = null,
    val title: String? = null,
    val description: String? = null,
    val category: String? = null,
    @SerialName("amount_minor") val amountMinor: Long? = null,
) {
    val key: String get() = "$type/$id"
}

internal suspend fun loadCarHistory(carId: String, after: HistoryEvent?): List<HistoryEvent> =
    SupabaseProvider.client.postgrest["car_history"].select {
        filter {
            eq("car_id", carId)
            if (after != null) {
                or {
                    lt("event_date", after.date)
                    and {
                        eq("event_date", after.date)
                        gt("event_type", after.type)
                    }
                    and {
                        eq("event_date", after.date)
                        eq("event_type", after.type)
                        lt("id", after.id)
                    }
                }
            }
        }
        order("event_date", Order.DESCENDING)
        order("event_type", Order.ASCENDING)
        order("id", Order.DESCENDING)
        // Одна дополнительная строка показывает, есть ли следующая страница.
        limit(HISTORY_PAGE_SIZE + 1L)
    }.decodeList<HistoryEvent>()
