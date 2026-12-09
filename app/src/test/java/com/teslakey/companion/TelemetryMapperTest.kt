package com.teslakey.companion

import com.teslakey.companion.telemetry.TelemetryBridgeRepository
import com.teslakey.companion.telemetry.TelemetryMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryMapperTest {

    @Test
    fun `mapToFirebasePayload converts units and matches exact RTDB JSON shape`() {
        val sampleTeslemetryJson = """
            {
              "response": {
                "state": "online",
                "charge_state": {
                  "battery_level": 78,
                  "battery_range": 236.12,
                  "charging_state": "Charging",
                  "charger_power": 11,
                  "minutes_to_full_charge": 42,
                  "charge_limit_soc": 90
                },
                "vehicle_state": {
                  "odometer": 7736.09,
                  "locked": true,
                  "sentry_mode": false,
                  "tpms_pressure_fl": 2.91,
                  "tpms_pressure_fr": 2.89,
                  "tpms_pressure_rl": 2.84,
                  "tpms_pressure_rr": 2.92,
                  "car_version": "2025.2.6 abc123"
                },
                "climate_state": {
                  "inside_temp": 21.2,
                  "outside_temp": 4.8
                }
              }
            }
        """.trimIndent()

        val payload = TelemetryMapper.mapToFirebasePayload(sampleTeslemetryJson, nowEpochMs = 1733400000000L)

        assertEquals(78, payload.battery)
        assertEquals(380, payload.rangeKm)
        assertEquals(12450, payload.odometerKm)
        assertEquals("Charging", payload.charging.state)
        assertEquals(11.0, payload.charging.powerKw, 0.01)
        assertEquals(42, payload.charging.minutesToFull)
        assertEquals(90, payload.charging.limit)
        assertEquals(21, payload.insideTemp)
        assertEquals(5, payload.outsideTemp)
        assertTrue(payload.locked)
        assertFalse(payload.sentry)
        assertEquals(2.9, payload.tires.fl, 0.01)
        assertEquals(2.9, payload.tires.fr, 0.01)
        assertEquals(2.8, payload.tires.rl, 0.01)
        assertEquals(2.9, payload.tires.rr, 0.01)
        assertEquals("2025.2.6", payload.software)
        assertEquals(1733400000000L, payload.updatedAt)
        val encoded = TelemetryMapper.encodePayloadJson(payload)
        assertTrue(encoded.contains("\"battery\":78"))
    }

    @Test
    fun `isVehicleAsleep detects asleep and offline states without waking car`() {
        assertTrue(TelemetryMapper.isVehicleAsleep("""{"response":{"state":"asleep"}}"""))
        assertTrue(TelemetryMapper.isVehicleAsleep("""{"state":"offline"}"""))
        assertFalse(TelemetryMapper.isVehicleAsleep("""{"response":{"state":"online"}}"""))
    }

    @Test
    fun `buildFirebaseTelemetryEndpoint formats RTDB path and ignores non-https URLs`() {
        assertNull(TelemetryBridgeRepository.buildFirebaseTelemetryEndpoint("http://insecure.firebaseio.com", "5YJYGDEF1LF009721"))
        assertEquals(
            "https://demo-rtdb.firebaseio.com/vehicles/5YJYGDEF1LF009721/telemetry.json",
            TelemetryBridgeRepository.buildFirebaseTelemetryEndpoint("https://demo-rtdb.firebaseio.com/", "5yjygdef1lf009721")
        )
    }
}
