package com.autolog.app.domain

data class CarPhotoInfo(
    val carId: String,
    val updatedAt: String
)

interface CarRepository {
    suspend fun getCars(): List<Car>

    suspend fun getCar(carId: String): Car

    suspend fun decodeVin(vin: String): VinPreview

    suspend fun createCar(
        vin: String,
        licensePlate: String?,
        initialMileage: Int,
        requestId: String = java.util.UUID.randomUUID().toString(),
        recordedOn: String = java.time.LocalDate.now().toString()
    ): Car

    suspend fun createCarManually(
        brand: String,
        model: String,
        year: Int,
        vin: String?,
        licensePlate: String?,
        initialMileage: Int,
        recordedOn: String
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

    suspend fun updateExpense(expenseId: String, description: String, amountMinor: Long, spentOn: String, mileage: Int)

    suspend fun updateLicensePlate(carId: String, licensePlate: String?): Car

    suspend fun getDocuments(carId: String): List<Document>

    suspend fun beginDocumentUpload(carId: String, documentId: String, name: String, originalFilename: String, sizeBytes: Long): Pair<String, String>

    suspend fun uploadDocument(bucket: String, storagePath: String, bytes: ByteArray)

    suspend fun completeDocumentUpload(documentId: String)

    suspend fun deleteDocument(documentId: String)

    suspend fun downloadDocument(documentId: String): ByteArray

    suspend fun listCarsWithPhotos(): List<CarPhotoInfo>

    suspend fun downloadCarPhoto(carId: String): ByteArray?

    suspend fun uploadCarPhoto(carId: String, bytes: ByteArray)

    suspend fun deleteCarPhoto(carId: String)

    suspend fun getServiceReminderStatuses(carId: String?): List<ServiceReminderStatus>

    suspend fun getServiceReminderPresets(): List<ServiceReminderPreset>

    suspend fun createServiceReminder(
        carId: String,
        serviceRecordId: String,
        presetCode: String?,
        title: String?,
        action: String,
        intervalKm: Long?,
        intervalMonths: Long?
    )

    suspend fun rebindServiceReminder(reminderId: String, carId: String, serviceRecordId: String)

    suspend fun getPendingReminderNotifications(): List<ServiceReminderStatus>

    suspend fun ackServiceNotification(reminderId: String, notificationKey: String)

    suspend fun updateServiceReminder(
        reminderId: String,
        carId: String,
        title: String,
        intervalKm: Long?,
        intervalMonths: Long?,
        notificationsEnabled: Boolean
    )

    suspend fun deleteServiceReminder(reminderId: String, carId: String)
}
