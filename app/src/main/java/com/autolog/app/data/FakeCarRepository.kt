package com.autolog.app.data

import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.VinPreview
import kotlinx.coroutines.delay

object FakeCarRepository : CarRepository {

    private val cars = mutableListOf(
        Car(
            id = "24b9f425-7e38-4f0b-8f23-d4a47b9e6d16",
            vin = "1HGCM82633A004352",
            brand = "HONDA",
            model = "Accord",
            year = 2003,
            licensePlate = null,
            currentMileage = 125000
        )
    )

    override suspend fun getCars(): List<Car> {
        delay(300)
        return cars.toList()
    }

    private val previews = listOf(
        VinPreview(vin = "1HGCM82633A004352", brand = "HONDA", model = "Accord", year = 2003),
        VinPreview(vin = "XTAGFK150T0000001", brand = "LADA", model = "Vesta", year = 2026)
    ).associateBy { it.vin }

    override suspend fun decodeVin(vin: String): VinPreview {
        delay(500)
        return previews[vin] ?: throw NoSuchElementException("Нет учебного примера для этого VIN")
    }

    override suspend fun createCar(
        vin: String,
        licensePlate: String?,
        initialMileage: Int
    ): Car {
        delay(500)
        if (cars.any { it.vin == vin }) {
            throw IllegalStateException("VIN_ALREADY_EXISTS")
        }
        val preview = decodeVin(vin)
        val car = Car(
            id = java.util.UUID.randomUUID().toString(),
            vin = vin,
            brand = preview.brand,
            model = preview.model,
            year = preview.year,
            licensePlate = licensePlate,
            currentMileage = initialMileage
        )
        cars.add(car)
        return car
    }
}
