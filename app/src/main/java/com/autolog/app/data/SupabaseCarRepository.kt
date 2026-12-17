package com.autolog.app.data

import com.autolog.app.domain.Car
import com.autolog.app.domain.CarPhotoInfo
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.Document
import com.autolog.app.domain.Expense
import com.autolog.app.domain.MileageRecord
import com.autolog.app.domain.ServiceRecord
import com.autolog.app.domain.ServiceReminderPreset
import com.autolog.app.domain.ServiceReminderStatus
import com.autolog.app.domain.VinPreview
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.exceptions.RestException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
data class CarDto(
    val id: String,
    val vin: String?,
    val brand: String,
    val model: String,
    val year: Int,
    val license_plate: String? = null,
    val current_mileage: Long,
    val created_at: String,
    val updated_at: String
)

@Serializable
data class MileageRecordDto(
    val id: String,
    val car_id: String,
    val mileage: Int,
    val recorded_on: String
)

@Serializable
data class ServiceRecordDto(
    val id: String,
    val car_id: String,
    val title: String,
    val description: String? = null,
    val performed_on: String,
    val mileage: Int,
    val cost_minor: Long? = null,
    val currency: String = "RUB"
)

@Serializable
data class ExpenseDto(
    val id: String,
    val car_id: String,
    val category: String,
    val description: String? = null,
    val amount_minor: Long,
    val currency: String = "RUB",
    val spent_on: String,
    val mileage: Int? = null
)

@Serializable
data class ServiceReminderPresetDto(
    val code: String,
    val title: String,
    val action: String,
    val interval_km: Long? = null,
    val interval_months: Long? = null
)

@Serializable
data class ServiceReminderStatusDto(
    val id: String,
    val car_id: String,
    val service_record_id: String? = null,
    val preset_code: String? = null,
    val action: String,
    val title: String,
    val interval_km: Long? = null,
    val interval_months: Long? = null,
    val performed_on: String? = null,
    val service_mileage: Long? = null,
    val remaining_km: Long? = null,
    val remaining_days: Long? = null,
    val priority: Int,
    val interval_used_percent: Int,
    val status: String,
    val reason: String? = null,
    val notification_key: String? = null,
    val notification_pending: Boolean,
    val notifications_enabled: Boolean = true
)

@Serializable
data class DocumentDto(
    val id: String,
    val car_id: String,
    val name: String,
    val original_filename: String,
    val storage_path: String,
    val mime_type: String = "application/pdf",
    val size_bytes: Long,
    val status: String
)

@Serializable
data class CarPhotoDto(
    val car_id: String,
    val updated_at: String
)

@Serializable
data class VinDecodedDto(
    val vin: String,
    val brand: String,
    val model: String,
    val year: Int
)

@Serializable
data class CreateCarResponseDto(
    val car: CarDto,
    val initial_mileage_record: kotlinx.serialization.json.JsonElement? = null
)

@Serializable
data class EdgeResponseDto<T>(
    val data: T
)

@Serializable
data class MileageAddResponseDto(
    val record: MileageRecordDto,
    val current_mileage: Long
)

@Serializable
data class BeginUploadDto(
    val bucket: String,
    val storage_path: String
)

class VinAlreadyExistsException : Exception()
class VinLookupException(message: String) : Exception(message)

@Serializable
private data class VinErrorEnvelope(val error: VinErrorDetails)
@Serializable
private data class VinErrorDetails(val code: String)

internal fun vinFailure(responseBody: String): Exception {
    val code = runCatching {
        Json { ignoreUnknownKeys = true }.decodeFromString<VinErrorEnvelope>(responseBody).error.code
    }.getOrNull()
    if (code == "VIN_ALREADY_EXISTS") return VinAlreadyExistsException()
    val message = when (code) {
        "VIN_INCOMPLETE" -> "По этому VIN пока не удалось определить марку, модель и год."
        "VIN_QUOTA_EXHAUSTED" -> "Бесплатный лимит VIN-сервиса на этот месяц исчерпан."
        "VIN_INVALID" -> "Проверьте символы VIN."
        "RATE_LIMITED" -> "Слишком много запросов. Попробуйте чуть позже."
        else -> "VIN-сервис сейчас недоступен. Попробуйте позже."
    }
    return VinLookupException(message)
}

class SupabaseCarRepository : CarRepository {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun getCars(): List<Car> = withContext(Dispatchers.IO) {
        try {
            val rows = SupabaseProvider.client.postgrest["cars"]
                .select {
                    filter { eq("status", "active") }
                    order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                }
                .decodeList<CarDto>()
            rows.map { it.toDomain() }
        } catch (e: RestException) {
            throw RuntimeException("Не удалось загрузить машины: ${e.message}", e)
        }
    }

    override suspend fun decodeVin(vin: String): VinPreview = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("vin", vin) }
        val response = try {
            SupabaseProvider.client.functions.invoke(
                function = "decode-vin",
                body = body,
                headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
            )
        } catch (e: RestException) {
            throw vinFailure(e.error)
        }
        parseEdgeResponse<VinDecodedDto>(response).toPreview()
    }

    override suspend fun createCar(vin: String, licensePlate: String?, initialMileage: Int, requestId: String, recordedOn: String): Car = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("id", requestId)
            put("vin", vin)
            licensePlate?.let { put("license_plate", it) }
            put("initial_mileage", initialMileage)
            put("recorded_on", recordedOn)
        }
        val response = try {
            SupabaseProvider.client.functions.invoke(
                function = "create-car",
                body = body,
                headers = Headers.build {
                    append(HttpHeaders.ContentType, "application/json")
                }
            )
        } catch (e: RestException) {
            throw vinFailure(e.error)
        }
        val parsed = parseEdgeResponse<CreateCarResponseDto>(response)
        parsed.car.toDomain()
    }

    override suspend fun createCarManually(
        brand: String,
        model: String,
        year: Int,
        vin: String?,
        licensePlate: String?,
        initialMileage: Int,
        recordedOn: String
    ): Car = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("mode", "manual")
            put("id", UUID.randomUUID().toString())
            put("brand", brand)
            put("model", model)
            put("year", year)
            if (vin.isNullOrBlank()) {
                put("vin", kotlinx.serialization.json.JsonNull)
            } else {
                put("vin", vin)
            }
            licensePlate?.let { put("license_plate", it) }
            put("initial_mileage", initialMileage)
            put("recorded_on", recordedOn)
        }
        val response = try {
            SupabaseProvider.client.functions.invoke(
                function = "create-car",
                body = body,
                headers = Headers.build {
                    append(HttpHeaders.ContentType, "application/json")
                }
            )
        } catch (e: RestException) {
            if (e.message?.contains("VIN_ALREADY_EXISTS") == true) {
                throw VinAlreadyExistsException()
            }
            throw e
        }
        val parsed = parseEdgeResponse<CreateCarResponseDto>(response)
        parsed.car.toDomain()
    }

    override suspend fun updateLicensePlate(carId: String, licensePlate: String?): Car = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            if (licensePlate == null) put("license_plate", kotlinx.serialization.json.JsonNull)
            else put("license_plate", licensePlate)
        }
        SupabaseProvider.client.postgrest["cars"]
            .update({
                set("license_plate", licensePlate)
            }) {
                filter { eq("id", carId) }
            }
        val rows = SupabaseProvider.client.postgrest["cars"]
            .select { filter { eq("id", carId) } }
            .decodeList<CarDto>()
        rows.first().toDomain()
    }

    override suspend fun getDocuments(carId: String): List<Document> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["documents"]
            .select {
                filter { eq("car_id", carId); eq("status", "ready") }
                order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            }
            .decodeList<DocumentDto>()
        rows.map { it.toDomain() }
    }

    override suspend fun beginDocumentUpload(carId: String, documentId: String, name: String, originalFilename: String, sizeBytes: Long): Pair<String, String> = withContext(Dispatchers.IO) {
        val params = buildJsonObject {
            put("id", documentId)
            put("car_id", carId)
            put("name", name)
            put("original_filename", originalFilename)
            put("size_bytes", sizeBytes)
        }
        val result = SupabaseProvider.client.postgrest.rpc("begin_document_upload", params)
            .decodeAs<BeginUploadDto>()
        result.bucket to result.storage_path
    }

    override suspend fun uploadDocument(bucket: String, storagePath: String, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.storage.from(bucket).upload(storagePath, bytes) {
            contentType = io.ktor.http.ContentType.Application.Pdf
        }
    }

    override suspend fun completeDocumentUpload(documentId: String): Unit = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("document_id", documentId) }
        SupabaseProvider.client.functions.invoke(
            function = "complete-document-upload",
            body = body,
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
        )
    }

    override suspend fun deleteDocument(documentId: String): Unit = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("document_id", documentId) }
        SupabaseProvider.client.functions.invoke(
            function = "delete-document",
            body = body,
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
        )
    }

    override suspend fun downloadDocument(documentId: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("document_id", documentId) }
        val response = SupabaseProvider.client.functions.invoke(
            function = "download-document",
            body = body,
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
        )
        response.bodyAsBytes()
    }

    override suspend fun listCarsWithPhotos(): List<CarPhotoInfo> = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("action", "list") }
        val response = SupabaseProvider.client.functions.invoke(
            function = "car-photo",
            body = body,
            headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
        )
        parseEdgeResponse<List<CarPhotoDto>>(response).map { CarPhotoInfo(it.car_id, it.updated_at) }
    }

    override suspend fun downloadCarPhoto(carId: String): ByteArray? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("action", "download")
            put("car_id", carId)
        }
        try {
            val response = SupabaseProvider.client.functions.invoke(
                function = "car-photo",
                body = body,
                headers = Headers.build { append(HttpHeaders.ContentType, "application/json") }
            )
            response.bodyAsBytes()
        } catch (e: RestException) {
            if (e.response.status.value == 404) null else throw e
        }
    }

    override suspend fun uploadCarPhoto(carId: String, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
            ?: throw IllegalStateException("Нет активной сессии")
        SupabaseProvider.client.storage.from("car-photos").upload("$userId/$carId/cover.jpg", bytes) {
            upsert = true
            contentType = io.ktor.http.ContentType.Image.JPEG
        }
    }

    override suspend fun deleteCarPhoto(carId: String): Unit = withContext(Dispatchers.IO) {
        val userId = SupabaseProvider.client.auth.currentUserOrNull()?.id
            ?: throw IllegalStateException("Нет активной сессии")
        SupabaseProvider.client.storage.from("car-photos").delete(listOf("$userId/$carId/cover.jpg"))
    }

    override suspend fun getServiceRecords(carId: String): List<ServiceRecord> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["service_records"]
            .select {
                filter { eq("car_id", carId) }
                order("performed_on", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            }
            .decodeList<ServiceRecordDto>()
        rows.map { it.toDomain() }
    }

    override suspend fun addServiceRecord(carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?): ServiceRecord = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("car_id", carId)
            put("title", title)
            put("performed_on", performedOn)
            put("mileage", mileage)
            costMinor?.let { put("cost_minor", it) }
            put("currency", "RUB")
        }
        SupabaseProvider.client.postgrest["service_records"].insert(body)
        val rows = SupabaseProvider.client.postgrest["service_records"]
            .select { filter { eq("car_id", carId); eq("performed_on", performedOn) } }
            .decodeList<ServiceRecordDto>()
        rows.first { it.title == title && it.mileage == mileage }.toDomain()
    }

    override suspend fun updateServiceRecord(recordId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["service_records"]
            .update({
                set("title", title)
                set("performed_on", performedOn)
                set("mileage", mileage)
                costMinor?.let { set("cost_minor", it) }
            }) {
                filter { eq("id", recordId) }
            }
    }

    override suspend fun deleteServiceRecord(recordId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["service_records"]
            .delete { filter { eq("id", recordId) } }
    }

    override suspend fun getServiceReminderStatuses(carId: String?): List<ServiceReminderStatus> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["service_reminder_status"]
            .select {
                order("priority", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                order("id", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                if (carId != null) filter { eq("car_id", carId) }
            }
            .decodeList<ServiceReminderStatusDto>()
        rows.map { it.toDomain() }
    }

    override suspend fun getServiceReminderPresets(): List<ServiceReminderPreset> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["service_reminder_presets"]
            .select {
                order("code", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
            }
            .decodeList<ServiceReminderPresetDto>()
        rows.map { it.toDomain() }
    }

    override suspend fun createServiceReminder(
        carId: String,
        serviceRecordId: String,
        presetCode: String?,
        title: String?,
        action: String,
        intervalKm: Long?,
        intervalMonths: Long?
    ): Unit = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("car_id", carId)
            put("service_record_id", serviceRecordId)
            if (presetCode != null) {
                put("preset_code", presetCode)
                title?.let { put("title", it) }
            } else {
                put("title", title ?: throw IllegalArgumentException("title is required"))
                put("action", action)
                intervalKm?.let { put("interval_km", it) }
                intervalMonths?.let { put("interval_months", it) }
            }
        }
        SupabaseProvider.client.postgrest["service_reminders"].insert(body)
    }

    override suspend fun rebindServiceReminder(reminderId: String, carId: String, serviceRecordId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["service_reminders"]
            .update({
                set("service_record_id", serviceRecordId)
            }) {
                filter { eq("id", reminderId); eq("car_id", carId) }
            }
    }

    override suspend fun getPendingReminderNotifications(): List<ServiceReminderStatus> = withContext(Dispatchers.IO) {
        val dtos = mutableListOf<ServiceReminderStatusDto>()
        val pageSize = 50L
        var currentOffset = 0L
        while (true) {
            val page: List<ServiceReminderStatusDto> = SupabaseProvider.client.postgrest["service_reminder_status"]
                .select {
                    filter { eq("notification_pending", true) }
                    order("priority", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    order("id", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                    range(currentOffset, currentOffset + pageSize - 1)
                }
                .decodeList<ServiceReminderStatusDto>()
            dtos.addAll(page)
            if (page.size.toLong() < pageSize) break
            currentOffset += pageSize
        }
        dtos.map { it.toDomain() }
    }

    override suspend fun ackServiceNotification(reminderId: String, notificationKey: String): Unit = withContext(Dispatchers.IO) {
        val params = buildJsonObject {
            put("reminder_id", reminderId)
            put("notification_key", notificationKey)
        }
        SupabaseProvider.client.postgrest.rpc("ack_service_notification", params)
    }

    override suspend fun updateServiceReminder(
        reminderId: String,
        carId: String,
        title: String,
        intervalKm: Long?,
        intervalMonths: Long?,
        notificationsEnabled: Boolean
    ): Unit = withContext(Dispatchers.IO) {
        val fields = LinkedHashMap<String, JsonElement>()
        fields["title"] = JsonPrimitive(title)
        fields["interval_km"] = intervalKm?.let { JsonPrimitive(it) } ?: JsonNull
        fields["interval_months"] = intervalMonths?.let { JsonPrimitive(it) } ?: JsonNull
        fields["notifications_enabled"] = JsonPrimitive(notificationsEnabled)
        SupabaseProvider.client.postgrest["service_reminders"]
            .update(JsonObject(fields)) {
                filter { eq("id", reminderId); eq("car_id", carId) }
            }
    }

    override suspend fun deleteServiceReminder(reminderId: String, carId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["service_reminders"]
            .delete { filter { eq("id", reminderId); eq("car_id", carId) } }
    }

    override suspend fun getExpenses(carId: String): List<Expense> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["expenses"]
            .select {
                filter { eq("car_id", carId) }
                order("spent_on", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            }
            .decodeList<ExpenseDto>()
        rows.map { it.toExpenseDomain() }
    }

    override suspend fun deleteExpense(expenseId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["expenses"]
            .delete { filter { eq("id", expenseId) } }
    }

    override suspend fun addExpenseFromService(carId: String, title: String, amountMinor: Long, spentOn: String, mileage: Int): Expense = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("car_id", carId)
            put("category", "other")
            put("description", title)
            put("amount_minor", amountMinor)
            put("currency", "RUB")
            put("spent_on", spentOn)
            put("mileage", mileage)
        }
        SupabaseProvider.client.postgrest["expenses"].insert(body)
        val rows = SupabaseProvider.client.postgrest["expenses"]
            .select {
                filter { eq("car_id", carId); eq("spent_on", spentOn); eq("amount_minor", amountMinor) }
            }
            .decodeList<ExpenseDto>()
        rows.first { it.description == title }.toExpenseDomain()
    }

    override suspend fun updateExpense(expenseId: String, description: String, amountMinor: Long, spentOn: String, mileage: Int): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["expenses"]
            .update({
                set("description", description)
                set("amount_minor", amountMinor)
                set("spent_on", spentOn)
                set("mileage", mileage)
            }) {
                filter { eq("id", expenseId) }
            }
    }

    override suspend fun getCar(carId: String): Car = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["cars"]
            .select {
                filter { eq("id", carId) }
            }
            .decodeList<CarDto>()
        rows.firstOrNull()?.toDomain()
            ?: throw RuntimeException("NOT_FOUND")
    }

    override suspend fun getMileageRecords(carId: String): List<MileageRecord> = withContext(Dispatchers.IO) {
        val rows = SupabaseProvider.client.postgrest["mileage_records"]
            .select {
                filter { eq("car_id", carId) }
                order("recorded_on", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            }
            .decodeList<MileageRecordDto>()
        rows.map { it.toDomain() }
    }

    override suspend fun deleteMileageRecord(recordId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["mileage_records"]
            .delete {
                filter { eq("id", recordId) }
            }
    }

    override suspend fun updateMileageRecord(recordId: String, mileage: Int, recordedOn: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.postgrest["mileage_records"]
            .update({
                set("mileage", mileage)
                set("recorded_on", recordedOn)
            }) {
                filter { eq("id", recordId) }
            }
    }

    override suspend fun addMileageRecord(carId: String, mileage: Int, recordedOn: String): MileageRecord = withContext(Dispatchers.IO) {
        val params = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("car_id", carId)
            put("mileage", mileage)
            put("recorded_on", recordedOn)
        }
        val result = SupabaseProvider.client.postgrest.rpc("add_mileage_record", params)
            .decodeAs<MileageAddResponseDto>()
        result.record.toDomain()
    }

    override suspend fun deleteCar(carId: String): Unit = withContext(Dispatchers.IO) {
        SupabaseProvider.client.functions.invoke(
            function = "delete-car",
            body = buildJsonObject { put("car_id", carId) },
            headers = Headers.build {
                append(HttpHeaders.ContentType, "application/json")
            }
        )
    }

    private suspend inline fun <reified T> parseEdgeResponse(response: HttpResponse): T {
        val text = response.bodyAsText()
        val wrapped = json.decodeFromString<EdgeResponseDto<T>>(text)
        return wrapped.data
    }

    private fun VinDecodedDto.toPreview() = VinPreview(
        vin = vin,
        brand = brand,
        model = model,
        year = year
    )

    private fun DocumentDto.toDomain() = Document(
        id = id,
        carId = car_id,
        name = name,
        originalFilename = original_filename,
        mimeType = mime_type,
        sizeBytes = size_bytes,
        status = status
    )

    private fun ServiceRecordDto.toDomain() = ServiceRecord(
        id = id,
        carId = car_id,
        title = title,
        description = description,
        performedOn = performed_on,
        mileage = mileage,
        costMinor = cost_minor
    )

    private fun ServiceReminderPresetDto.toDomain() = ServiceReminderPreset(
        code = code,
        title = title,
        action = action,
        interval_km = interval_km,
        interval_months = interval_months
    )

    private fun ServiceReminderStatusDto.toDomain() = ServiceReminderStatus(
        id = id,
        car_id = car_id,
        service_record_id = service_record_id,
        preset_code = preset_code,
        action = action,
        title = title,
        interval_km = interval_km,
        interval_months = interval_months,
        performed_on = performed_on,
        service_mileage = service_mileage,
        remaining_km = remaining_km,
        remaining_days = remaining_days,
        priority = priority,
        interval_used_percent = interval_used_percent,
        status = status,
        reason = reason,
        notification_key = notification_key,
        notification_pending = notification_pending,
        notifications_enabled = notifications_enabled
    )

    private fun ExpenseDto.toExpenseDomain() = Expense(
        id = id,
        carId = car_id,
        category = category,
        description = description,
        amountMinor = amount_minor,
        spentOn = spent_on,
        mileage = mileage
    )

    private fun MileageRecordDto.toDomain() = MileageRecord(
        id = id,
        carId = car_id,
        mileage = mileage,
        recordedOn = recorded_on
    )
    private fun CarDto.toDomain() = Car(
        id = id,
        vin = vin,
        brand = brand,
        model = model,
        year = year,
        licensePlate = license_plate,
        currentMileage = current_mileage.toInt()
    )
}
