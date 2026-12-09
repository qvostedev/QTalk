package com.qvoste.qtalk.ui.calls.model

import androidx.compose.ui.graphics.Color

internal enum class AppSection(val title: String) {
    CALLS("Звонки"),
    CONTACTS("Контакты"),
    SETTINGS("Настройки"),
    NOTIFICATIONS("Уведомления")
}

internal enum class CallFilter(val title: String) {
    ALL("Все"), MISSED("Пропущенные"), OUTGOING("Исходящие"), INCOMING("Входящие")
}

internal enum class ContactFilter(val title: String) {
    ALL("Все"), CLIENTS("Клиенты"), EMPLOYEES("Сотрудники")
}

data class Contact(
    val name: String,
    val number: String,
    val favorite: Boolean,
    val position: String = "",
    val department: String = "",
    val company: String = "",
    val telegram: String = "",
    val office: String = "",
    val phone: String = "",
    val source: ContactSource = ContactSource.LEGACY,
    val status: EmployeeStatus = EmployeeStatus.OFFLINE,
    val avatarUrl: String = "",
    // Derived from the signed-in user's organization, not persisted in the directory.
    val isEmployee: Boolean = false,
    val originalAvatarUrl: String = ""
)

internal fun List<Contact>.classifyForAccount(accountNumber: String): List<Contact> {
    val ownNumber = accountNumber.normalizedContactNumber()
    val ownContact = if (ownNumber.isBlank()) null else
        firstOrNull { it.source == ContactSource.DIRECTORY && it.number.normalizedContactNumber() == ownNumber }
            ?: firstOrNull { it.number.normalizedContactNumber() == ownNumber }
    val organization = ownContact?.organizationKey().orEmpty()
    return map { contact -> contact.copy(isEmployee = ownNumber.isNotBlank() &&
        (contact.number.normalizedContactNumber() == ownNumber || organization.isNotBlank() &&
        contact.organizationKey() == organization)) }
}

private fun Contact.organizationKey(): String {
    if (company.isNotBlank()) return company.normalizedOrganization()
    val normalizedOffice = office.normalizedOrganizationWhitespace()
    val organization = normalizedOffice.withoutBranchAddress()
    // In legacy sheets, Office may contain both organization and branch address.
    // A plain office/address without an organization is not an organization key.
    return organization.takeIf { it != normalizedOffice }.orEmpty()
}

private fun String.normalizedOrganizationWhitespace(): String = trim().split(Regex("[\\s\\u00a0]+")).joinToString(" ").lowercase()

private fun String.normalizedOrganization(): String {
    return normalizedOrganizationWhitespace().withoutBranchAddress()
}

private fun String.withoutBranchAddress(): String = replace(
    Regex("\\s+(?:(?:ул\\.?|улица|проспект|пр-т|переулок|пер\\.?)\\s+)?[\\p{L}.-]+,\\s*\\d[\\p{L}\\d /.-]*$"), ""
).trim().trimEnd(' ', '·', '•', '-', '—', ':')

enum class ContactSource { LEGACY, DIRECTORY, LOCAL }

enum class EmployeeStatus(val sheetValue: String, val label: String) {
    AVAILABLE("Доступен", "На рабочем месте"),
    AWAY("Отошёл", "Отошёл"),
    BUSY("Занят", "Занят"),
    OFFLINE("Не в сети", "Не в сети");

    val manualChoice: Boolean get() = this == AVAILABLE || this == AWAY

    companion object {
        fun fromSheet(value: String): EmployeeStatus {
            val normalized = value.trim()
            return when {
                normalized.equals(AWAY.sheetValue, ignoreCase = true) ||
                    normalized.equals("отошел", ignoreCase = true) -> AWAY
                normalized.equals(AVAILABLE.sheetValue, ignoreCase = true) ||
                    normalized.equals("на рабочем месте", ignoreCase = true) -> AVAILABLE
                else -> entries.firstOrNull { it.sheetValue.equals(normalized, ignoreCase = true) } ?: OFFLINE
            }
        }
    }
}

data class HistoryItem(
    val id: String,
    val name: String,
    val number: String,
    val direction: String,
    val startedAtEpochMillis: Long,
    val telegram: String = "",
    val missed: Boolean = false,
    val missedAcknowledged: Boolean = false,
    val durationSeconds: Long? = null,
    val avatarUrl: String = ""
)

internal fun telegramMatchesQuery(telegram: String, query: String): Boolean {
    val handle = query.withoutSearchWhitespace().removePrefix("@")
    return handle.isNotEmpty() && telegram.withoutSearchWhitespace().removePrefix("@")
        .contains(handle, ignoreCase = true)
}

internal fun String.withoutSearchWhitespace(): String = filterNot { it.isWhitespace() }

internal fun Contact.matchesSearch(query: String): Boolean {
    val normalized = query.withoutSearchWhitespace()
    return listOf(name, number, company, department, position, office, phone).any {
        it.withoutSearchWhitespace().contains(normalized, ignoreCase = true)
    } || telegramMatchesQuery(telegram, normalized)
}

internal fun HistoryItem.matchesSearch(query: String): Boolean {
    val normalized = query.withoutSearchWhitespace()
    return name.withoutSearchWhitespace().contains(normalized, ignoreCase = true) ||
        number.withoutSearchWhitespace().contains(normalized) || telegramMatchesQuery(telegram, normalized)
}

internal fun Contact.latestFrom(contacts: List<Contact>): Contact? = contacts.firstOrNull {
    it.source == source && when {
        number.isNotBlank() -> it.number.normalizedContactNumber() == number.normalizedContactNumber()
        phone.isNotBlank() -> it.phone.normalizedContactNumber() == phone.normalizedContactNumber()
        else -> it.name == name && it.telegram == telegram
    }
}

// Пара цветов аватара стабильно вычисляется из имени или номера.
internal fun avatarGradientFor(value: String): List<Color> {
    val gradients = listOf(
        listOf(Color(0xFF17376B), Color(0xFF416FC9)),
        listOf(Color(0xFF370067), Color(0xFF6D00CD)),
        listOf(Color(0xFF123B52), Color(0xFF247EA0)),
        listOf(Color(0xFF4A082D), Color(0xFFA91665)),
        listOf(Color(0xFF0B403B), Color(0xFF168B7D)),
        listOf(Color(0xFF352044), Color(0xFF8050A0))
    )
    return gradients[(value.hashCode() and Int.MAX_VALUE) % gradients.size]
}

internal fun initialsForName(name: String): String {
    if (name.none(Char::isLetter)) return "?"
    return name.trim().split(Regex("\\s+"))
        .filter { part -> part.any(Char::isLetter) }
        .take(2)
        .joinToString("") { part -> part.first(Char::isLetter).uppercase() }
        .ifBlank { "?" }
}

// Храним Telegram в одном читаемом формате.
internal fun normalizeTelegramInput(value: String): String {
    val username = value.trim()
        .removePrefix("https://t.me/")
        .removePrefix("http://t.me/")
        .removePrefix("t.me/")
        .removePrefix("@")
        .filter { it.isLetterOrDigit() || it == '_' }
    return if (username.isBlank()) "" else "@$username"
}

internal fun formatDuration(totalSeconds: Int): String {
    val minutes = (totalSeconds / 60).toString().padStart(2, '0')
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return "$minutes:$seconds"
}

internal val keypadRows = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("*", "0", "#")
)
