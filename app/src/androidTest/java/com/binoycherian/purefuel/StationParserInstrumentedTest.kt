package com.binoycherian.purefuel

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Android ships its own XML parser, so parsing is checked on a device too. */
@RunWith(AndroidJUnit4::class)
class StationParserInstrumentedTest {
    @Test fun parsesTheFeedWithAndroidsParser() {
        val xml = """<?xml version="1.0" encoding="ISO-8859-1"?><pdv_liste>
            <pdv id="1" latitude="4885000" longitude="235000" cp="91000"><ville>Évry</ville>
            <prix nom="Gazole" valeur="1.700" maj="2026-12-28 08:00:00"/></pdv></pdv_liste>"""
        val station = parseStations(
            xml.toByteArray(Charsets.ISO_8859_1).inputStream(), "2026-12-28T12:00:00"
        ).single()
        assertEquals("Évry", station.city)
        assertEquals(1.7, station.prices.single().value, 0.0001)
    }
}
