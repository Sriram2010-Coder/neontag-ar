package com.neontag.ar

import com.neontag.ar.engine.BlasterController
import com.neontag.ar.engine.FireResult
import com.neontag.ar.model.WeaponType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlasterControllerTest {

    @Test
    fun `overheat triggers lockout and cooldown device vents immediately`() {
        val blaster = BlasterController(WeaponType.RAIL_PISTOL, "neon_cyan", evenFootingEnabled = false)
        var now = 10_000L

        // Deagle .50 has 15 heat per shot; 7 shots = 100f -> overheats
        repeat(7) {
            val res = blaster.tryFire(now)
            assertTrue(res is FireResult.Fired)
            now += 400L
        }

        val stateAfterOverheat = blaster.getState(now)
        assertTrue(stateAfterOverheat.isOverheated)
        assertEquals(FireResult.Overheated, blaster.tryFire(now))

        // Cooldown Device vents immediately
        assertTrue(blaster.triggerCooldownDevice(now))
        val ventedState = blaster.getState(now)
        assertFalse(ventedState.isOverheated)
        assertEquals(0f, ventedState.heat, 0.01f)
    }

    @Test
    fun `even footing locks weapon stats to tournament preset`() {
        val blaster = BlasterController(WeaponType.RAIL_PISTOL, "gold_sovereign", evenFootingEnabled = true)
        val res = blaster.tryFire(10_000L) as FireResult.Fired
        assertEquals(25, res.damage)
    }
}
