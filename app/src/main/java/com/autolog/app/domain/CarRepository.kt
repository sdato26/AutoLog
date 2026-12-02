package com.autolog.app.domain

interface CarRepository {
    suspend fun getCars(): List<Car>
    suspend fun decodeVin(vin: String): VinPreview
    suspend fun createCar(
        vin: String,
        licensePlate: String?,
        initialMileage: Int,
        requestId: String = java.util.UUID.randomUUID().toString(),
        recordedOn: String = java.time.LocalDate.now().toString()
    ): Car

    suspend fun deleteCar(carId: String)
}