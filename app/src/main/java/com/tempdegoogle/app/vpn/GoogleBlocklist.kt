package com.tempdegoogle.app.vpn

object GoogleBlocklist {

    val telemetryDomains: Set<String> = setOf(
        "google-analytics.com",
        "ssl.google-analytics.com",
        "www.google-analytics.com",
        "app-measurement.com",
        "analytics.google.com",
        "firebaseinstallations.googleapis.com",
        "firebaselogging-pa.googleapis.com",
        "crashlyticsreports-pa.googleapis.com",
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "clientservices.googleapis.com",
        "safebrowsing.googleapis.com",
        "update.googleapis.com",
        "android.clients.google.com",
        "play.googleapis.com",
        "mtalk.google.com"
    )

    fun isBlockedDomain(host: String, extraDomains: Set<String> = emptySet()): Boolean {
        val normalized = host.trim().lowercase().trimEnd('.')
        if (normalized.isEmpty()) return false
        val all = if (extraDomains.isEmpty()) telemetryDomains else telemetryDomains + extraDomains
        return all.any { blocked ->
            normalized == blocked || normalized.endsWith(".$blocked")
        }
    }
}
