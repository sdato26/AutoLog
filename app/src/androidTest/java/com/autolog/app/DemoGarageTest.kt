package com.autolog.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.autolog.app.data.vinFailure
import com.autolog.app.data.CreateCarResponseDto
import com.autolog.app.data.EdgeResponseDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DemoGarageTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    @Test
    fun readsCarWhenServerAlsoReturnsMileageRecord() {
        val payload = """{"data":{"car":{"id":"test","vin":"XTAGFK150T0000001","brand":"LADA","model":"Vesta","year":2026,"current_mileage":123,"created_at":"2026-12-03","updated_at":"2026-12-03"},"initial_mileage_record":{"mileage":123}}}"""
        val response = Json { ignoreUnknownKeys = true }.decodeFromString<EdgeResponseDto<CreateCarResponseDto>>(payload)
        assertEquals("Vesta", response.data.car.model)
    }

    @Test
    fun unavailableModelAndMonthlyQuotaHaveDifferentMessages() {
        assertEquals("По этому VIN пока не удалось определить марку, модель и год.",
            vinFailure("""{"error":{"code":"VIN_INCOMPLETE","retryable":false}}""").message)
        assertEquals("Бесплатный лимит VIN-сервиса на этот месяц исчерпан.",
            vinFailure("""{"error":{"code":"VIN_QUOTA_EXHAUSTED"}}""").message)
    }

    @Test
    fun opensOrderAndKeepsServiceWithSelectedCar() {
        app.onNodeWithText("Посмотреть демо-гараж").performClick()
        app.onNodeWithText("Открыть заказ-наряд").performScrollTo().performClick()
        val document = hasContentDescription("Демонстрационный заказ-наряд на 4 500 рублей")
        app.waitUntil(10000) { app.onAllNodes(document).fetchSemanticsNodes().isNotEmpty() }
        app.onNodeWithText("К машине").performScrollTo().performClick()

        app.onNodeWithText("LADA Vesta").performClick()
        app.onNodeWithText("Записать ТО").performScrollTo().performClick()
        app.onNode(hasSetTextAction() and hasText("Что сделали")).performTextInput("Замена свечей")
        app.onNode(hasSetTextAction() and hasText("Стоимость, ₽ · необязательно")).performTextInput("850,50")
        app.onNodeWithText("Сохранить в демо").performScrollTo().performClick()
        val record = hasText("Замена свечей", substring = true) and hasText("850,50", substring = true)
        app.onNode(record).performScrollTo().assertIsDisplayed()

        app.onNodeWithText("Honda Accord").performScrollTo().performClick()
        app.onNode(record).assertDoesNotExist()
        app.onNodeWithText("LADA Vesta").performScrollTo().performClick()
        app.onNode(record).assertExists()
        app.onNodeWithText("Ко входу").performScrollTo().performClick()
        app.onNodeWithText("Посмотреть демо-гараж").assertIsDisplayed()
    }
}
