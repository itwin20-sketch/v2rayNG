package com.v2ray.ang.vm

import com.v2ray.ang.ui.mobile.main.SmartEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class JournalPeriod { Today, Yesterday, Date, Week, All }

internal enum class JournalFilter {
    All, Networks, Reserves, Errors, Settings;

    fun accepts(entry: SmartJournalEntry): Boolean = when (this) {
        All -> true
        Networks -> entry.event in networkEvents
        Reserves -> entry.event == SmartEvent.Reserve || entry.event == SmartEvent.ReserveConnected
        Errors -> entry.verified == false || entry.event in errorEvents ||
            entry.failure in setOf(SmartJournalFailure.Launch, SmartJournalFailure.Dns,
                SmartJournalFailure.Server, SmartJournalFailure.Request)
        Settings -> entry.event in setOf(SmartEvent.SettingsReceived, SmartEvent.SettingsApplied, SmartEvent.ModeSaved)
    }

    private companion object {
        val networkEvents = setOf(SmartEvent.NetworkAvailable, SmartEvent.NetworkLost, SmartEvent.NetworkLosing,
            SmartEvent.NetworkCapabilities, SmartEvent.NetworkChoice, SmartEvent.Handover,
            SmartEvent.SwitchedWifi, SmartEvent.SwitchedMobile, SmartEvent.NoNetwork)
        val errorEvents = setOf(SmartEvent.Exhausted, SmartEvent.RetryFailed, SmartEvent.Outage, SmartEvent.NetworkMonitorFailed)
    }
}

internal fun SmartJournalEntry.localDate(zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

internal fun selectJournalPeriod(
    entries: List<SmartJournalEntry>, period: JournalPeriod, today: LocalDate, chosen: LocalDate?, zone: ZoneId,
): List<SmartJournalEntry> = entries.filter { entry ->
    val day = entry.localDate(zone)
    when (period) {
        JournalPeriod.Today -> day == today
        JournalPeriod.Yesterday -> day == today.minusDays(1)
        JournalPeriod.Date -> day == chosen
        JournalPeriod.Week -> day in today.minusDays(6)..today
        JournalPeriod.All -> true
    }
}.sortedByDescending(SmartJournalEntry::time)

internal fun journalText(
    header: String,
    entries: List<SmartJournalEntry>,
    zone: ZoneId,
    dayLabel: (LocalDate) -> String,
    eventLabel: (SmartJournalEntry) -> String,
): String = buildString {
    appendLine(header)
    entries.groupBy { it.localDate(zone) }.forEach { (day, rows) ->
        appendLine()
        appendLine(dayLabel(day))
        rows.forEach { appendLine(eventLabel(it)); appendLine() }
    }
}
