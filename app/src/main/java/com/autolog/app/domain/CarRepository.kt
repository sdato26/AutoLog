package com.autolog.app.domain

interface CarRepository {
    suspend fun getCars(): List<Car>

    suspend fun getCar(carId: String): Car

    suspend fun decodeVin(vin: String): VinPreview

    suspend fun createCar(
        vin: String,
        licensePlate: String?,
        initialMileage: Int
    ): Car

    suspend fun deleteCar(carId: String)

    suspend fun getMileageRecords(carId: String): List<MileageRecord>

    suspend fun addMileageRecord(carId: String, mileage: Int, recordedOn: String): MileageRecord

    suspend fun updateMileageRecord(recordId: String, mileage: Int, recordedOn: String)

    suspend fun deleteMileageRecord(recordId: String)

    suspend fun getServiceRecords(carId: String): List<ServiceRecord>

    suspend fun addServiceRecord(carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?): ServiceRecord

    suspend fun updateServiceRecord(recordId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?)

    suspend fun deleteServiceRecord(recordId: String)

    suspend fun getExpenses(carId: String): List<Expense>

    suspend fun addExpenseFromService(carId: String, title: String, amountMinor: Long, spentOn: String, mileage: Int): Expense

    suspend fun deleteExpense(expenseId: String)
}
