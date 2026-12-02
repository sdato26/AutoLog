package com.autolog.app.data

import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.VinPreview
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.exceptions.RestException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
data class CarDto(
    val id: String,
    val vin: String,
    val brand: String,
    val model: String,
    val year: Int,
    val license_plate: String? = null,
    val current_mileage: Long,
    val created_at: String,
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
    val initial_mileage_record: String? = null
)

@Serializable
data class EdgeResponseDto<T>(
    val data: T
)

class VinAlreadyExistsException : Exception()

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
        val response = SupabaseProvider.client.functions.invoke(
            function = "decode-vin",
            body = body,
            headers = Headers.build {
                append(HttpHeaders.ContentType, "application/json")
            }
        )
        parseEdgeResponse<VinDecodedDto>(response).toPreview()
    }

    override suspend fun createCar(vin: String, licensePlate: String?, initialMileage: Int): Car = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("vin", vin)
            licensePlate?.let { put("license_plate", it) }
            put("initial_mileage", initialMileage)
            put("recorded_on", java.time.LocalDate.now().toString())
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
