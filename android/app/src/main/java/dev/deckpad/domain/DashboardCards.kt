package dev.deckpad.domain

import dev.deckpad.data.model.DashCard
import dev.deckpad.data.model.DeckSettings

/** Which cards the Dashboard shows, and why one may have nothing to show. */
object DashboardCards {
    private val PRESET = listOf(
        "cpu.usage" to "ring", "gpu.usage" to "ring", "ram.usage" to "ring", "gpu.temp" to "gauge", "cpu.temp" to "gauge",
        "net.down" to "line", "net.up" to "line", "gpu.mem.usage" to "ring", "disk.C.usage" to "bar", "disk.root.usage" to "bar",
        "battery.level" to "bar", "gpu.power" to "value", "cpu.power" to "value", "uptime" to "value",
    )

    fun card(metric: String, type: String? = null): DashCard {
        val (warn, crit) = VitalsPreset.thresholds(metric)
        return DashCard(metric, type ?: PRESET.firstOrNull { it.first == metric }?.second ?: guess(metric), warn, crit)
    }

    private fun guess(metric: String) = when {
        metric.startsWith("disk.") && metric.endsWith(".usage") -> "bar"
        metric.endsWith("usage") -> "ring"
        metric.endsWith(".temp") -> "gauge"
        metric.startsWith("net.") || metric.endsWith("read") || metric.endsWith("write") -> "line"
        else -> "value"
    }

    /** The cards to show. [available] is empty while the PC was never connected. */
    fun shown(deck: DeckSettings, available: Set<String>): List<DashCard> = deck.dashboard.distinctBy { it.metric }.ifEmpty {
        val preset = if (available.isEmpty()) PRESET.filterNot { it.first == "cpu.temp" }.take(6) else PRESET.filter { it.first in available }
        preset.map { card(it.first, it.second) }
    }

    /** Everything that can be switched on as well: not shown yet, single processor cores left out. */
    fun others(shown: List<DashCard>, available: Set<String>): List<DashCard> {
        val used = shown.map { it.metric }.toSet()
        val known = available.filterNot { it.startsWith("cpu.core.") }
        return (known + "cpu.temp").distinct().filterNot { it in used }.map { card(it) }
    }

    /** A readable name while the PC has not (yet) sent its own. */
    fun name(metric: String): String {
        NAMES[metric]?.let { return it }
        val (first, rest) = metric.substringBefore('.') to metric.substringAfter('.', "").replace('.', ' ')
        val head = if (first in setOf("cpu", "gpu", "ram")) first.uppercase() else first.replaceFirstChar(Char::uppercase)
        return "$head $rest".trim()
    }

    private val NAMES = mapOf(
        "cpu.usage" to "CPU", "gpu.usage" to "GPU", "ram.usage" to "RAM", "cpu.temp" to "CPU temp", "gpu.temp" to "GPU temp",
        "net.down" to "Download", "net.up" to "Upload", "gpu.mem.usage" to "VRAM", "battery.level" to "Battery", "uptime" to "Uptime",
    )

    /** Line cards are twice as wide. */
    fun wide(card: DashCard) = card.type == "line"

    fun whyEmpty(metric: String): String = when {
        metric in setOf("cpu.temp", "cpu.power", "cpu.clock") -> "Needs LibreHardwareMonitor running on the PC"
        metric.startsWith("gpu.") -> "The PC finds no graphics card sensor"
        metric.startsWith("battery.") -> "This PC has no battery"
        metric.startsWith("disk.") -> "This drive isn't connected"
        else -> "The PC doesn't report this right now"
    }

    /** [from] moved to [to]; unchanged when either is out of range. */
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> =
        if (from !in list.indices || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }
}
