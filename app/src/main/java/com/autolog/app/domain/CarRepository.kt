package com.autolog.app.domain

interface CarRepository {
    suspend fun getCars(): List<Car>
    suspend fun decodeVin(vin: String): VinPreview
    suspend fun createCar(
        vin: String,
        licensePlate: String?,
        initialMileage: Int
    ): Car

    suspend fun deleteCar(carId: String)
}