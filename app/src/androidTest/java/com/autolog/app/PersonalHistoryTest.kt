package com.autolog.app

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.autolog.app.data.HISTORY_PAGE_SIZE
import com.autolog.app.data.HistoryEvent
import com.autolog.app.domain.Car
import com.autolog.app.ui.screens.HistoryJournal
import com.autolog.app.ui.screens.rubles
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PersonalHistoryTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    private val first = Car("a", "vin1", "LADA", "Vesta", 2026, "Демо 1", 1500)
    private val second = first.copy(id = "b", licensePlate = "Демо 2")

    @Test
    fun retriesSameCursorAndKeepsEarlierRows() {
        val events = (0..HISTORY_PAGE_SIZE).map { index ->
            HistoryEvent("id-$index", "service", "2026-11-25", title = "Работа $index")
        }
        val cursors = mutableListOf<String?>()
        app.runOnUiThread {
            app.activity.setContent {
                HistoryJournal({ listOf(first) }, { car, after ->
                    assertEquals(first.id, car)
                    cursors.add(after?.id)
                    when {
                        after == null -> events
                        cursors.size == 2 -> throw java.io.IOException()
                        else -> listOf(events.last().copy(amountMinor = 85050))
                    }
                })
            }
        }
        val list = app.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Показать ещё"))
        app.onNodeWithText("Показать ещё").performClick()
        list.performScrollToNode(hasText("Повторить"))
        app.onNodeWithText("Повторить").performClick()
        list.performScrollToNode(hasText(rubles(85050)))
        app.onNodeWithText(rubles(85050)).assertIsDisplayed()
        app.onNodeWithText("Показать ещё").assertDoesNotExist()
        list.performScrollToIndex(0)
        app.onNodeWithText("Работа 0").assertIsDisplayed()
        app.runOnIdle { assertEquals(listOf(null, "id-49", "id-49"), cursors) }
    }

    @Test
    fun changingCarWhileLoadingShowsOnlyTheSelectedJournal() {
        val pending = CompletableDeferred<List<HistoryEvent>>()
        app.runOnUiThread {
            app.activity.setContent {
                HistoryJournal({ listOf(first, second) }, { car, _ ->
                    if (car == first.id) pending.await()
                    else listOf(
                        HistoryEvent("shared", "expense", "2026-11-25", category = "washing", amountMinor = 82550),
                        HistoryEvent("shared", "mileage", "2026-11-25", mileage = 1500),
                    )
                })
            }
        }
        app.onNodeWithText("LADA Vesta · Демо 1").performClick()
        app.onNodeWithText("LADA Vesta · Демо 2").performClick()
        pending.complete(listOf(HistoryEvent("a", "service", "2026-11-25", title = "ТО первой машины")))
        app.onNodeWithText("Мойка").assertIsDisplayed()
        app.onNodeWithText("1500 км").assertIsDisplayed()
        app.onNodeWithText("ТО первой машины").assertDoesNotExist()
    }
}
