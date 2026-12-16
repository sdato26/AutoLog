package com.autolog.app.ui.screens

object ErrorMessages {
    fun friendly(e: Throwable, context: String): String {
        val message = e.message ?: ""
        val code = Regex("\"code\"\\s*:\\s*\"([A-Z0-9_]+)\"").find(message)?.groupValues?.get(1)
        val key = (code ?: message).uppercase()

        return when {
            key.contains("MILEAGE_LAST_RECORD") ->
                "Это последняя запись пробега — удалить её нельзя. Сначала добавьте новую запись, потом удалите старую."
            key.contains("MILEAGE_OUT_OF_ORDER") || key.contains("PT409") ->
                "Пробег идёт по возрастанию вместе с датой. Проверьте, что дата и пробег записи не ломают этот порядок."
            key.contains("VIN_ALREADY_EXISTS") ->
                "Машина с таким VIN уже есть в вашем гараже."
            key.contains("VIN_INCOMPLETE") ->
                "Сервис не смог надёжно определить машину по VIN. Заполните данные вручную."
            key.contains("42501") || key.contains("PERMISSION") || key.contains("ROW_LEVEL_SECURITY") ->
                "Недостаточно прав для этого действия."
            key.contains("FILE_TOO_LARGE") || key.contains("413") ->
                "Файл слишком большой. Выберите документ поменьше."
            key.contains("UNAUTHORIZED") || key.contains("401") ->
                "Войдите в аккаунт заново."
            e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException ->
                "Нет соединения с сервером. Проверьте интернет и попробуйте ещё раз."
            else -> "$context. Попробуйте ещё раз."
        }
    }
}
