package com.niikelion.ic10_language.test.logic

import com.intellij.testFramework.fixtures.BareTestFixtureTestCase
import com.niikelion.ic10_language.logic.Constants
import com.niikelion.ic10_language.logic.DeviceDataRegistry
import com.niikelion.ic10_language.logic.Enums
import com.niikelion.ic10_language.logic.Instructions
import com.niikelion.ic10_language.logic.Macro
import com.niikelion.ic10_language.logic.Macros
import com.niikelion.ic10_language.logic.devices.Device
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SanitationUpdateTests : BareTestFixtureTestCase() {
    private fun check(name: String, expected: Double, vararg args: Double) = simulate {
        exec(name, reg("r0"), *args.map { num(it) }.toTypedArray())
        assert { register("r0", expected, 0.0) }
    }

    private val signBit = -9007199254740992.0 // -2^53

    @Test
    fun `rol rotates within 54 bits`() {
        check("rol", 8.0, 1.0, 3.0)
        check("rol", 5.0, 5.0, 0.0)
        check("rol", 5.0, 5.0, 54.0)
        check("rol", signBit, 1.0, 53.0)
        check("rol", 1.0, 2.0, 53.0)
        check("rol", 2.0, 4.0, -1.0)
        check("rol", -1.0, -1.0, 7.0)
        // -2^53 is reduced modulo 2^53 when read back
        check("rol", 0.0, signBit, 1.0)
    }

    @Test
    fun `ror rotates within 54 bits`() {
        check("ror", 1.0, 8.0, 3.0)
        check("ror", 5.0, 5.0, 54.0)
        check("ror", signBit, 1.0, 1.0)
        check("ror", 2.0, 1.0, 53.0)
        check("ror", 4.0, 2.0, -1.0)
        check("ror", 274877906944.0, 1.0, Int.MIN_VALUE.toDouble()) // 2^31 mod 54 = 38
    }

    @Test
    fun `clamp constrains to an inclusive range`() {
        check("clamp", 5.0, 5.0, 0.0, 10.0)
        check("clamp", 0.0, -5.0, 0.0, 10.0)
        check("clamp", 10.0, 15.0, 0.0, 10.0)
        check("clamp", 0.0, 5.0, 10.0, 0.0) // the maximum wins for an inverted range
        check("clamp", Double.NaN, Double.NaN, 0.0, 10.0)
    }

    @Test
    fun `sgn returns the sign`() {
        check("sgn", 1.0, 0.5)
        check("sgn", -1.0, -20.0)
        check("sgn", 0.0, 0.0)
        check("sgn", 0.0, Double.NaN)
    }

    @Test
    fun `approximate branches take a jump target as the fourth argument`() {
        for (name in listOf("bap", "bapal", "brap", "bna", "bnaal", "brna")) {
            val instruction = Instructions.get(name)!!
            assertEquals(listOf("a", "b", "c", "d"), instruction.arguments.map { it.name }, name)

            val equal = !name.contains("na")
            val start = 3
            val target = if (name.startsWith("br")) start + 10 else 10
            for (matches in listOf(true, false)) simulate {
                exec("j", num(start))
                exec(name, num(100), num(if (matches) 101 else 200), num(0.1), num(10))
                assert {
                    instructionIndex(if (matches == equal) target else start)
                    ra(if (matches == equal && name.endsWith("al")) start + 1 else 0)
                }
            }
        }
    }

    @Test
    fun `STR packs up to 6 characters`() {
        val str = Macros.get("STR")!!
        assertEquals(Macro.ParseResult.Success(0x414243444546), str.parse("ABCDEF"))
        assertEquals("Text exceeds 6 characters", assertIs<Macro.ParseResult.Failure>(str.parse("ABCDEFG")).error)
    }

    @Test
    fun `new logic types are available`() {
        val expected = mapOf("RatioMethane" to 18, "RatioHydrochloricAcid" to 290, "RatioOzone" to 292, "RatioOzoneOutput2" to 345)
        for ((name, value) in expected) {
            assertEquals(value.toDouble(), Constants.get(name)?.value, name)
            assertEquals(value.toDouble(), Enums.get("LogicType")?.values?.get(name)?.value, name)
            assertEquals(value, Device.properties[name], name)
        }
        assertEquals(14.0, Constants.get("RatioOxygen")?.value)
    }

    @Test
    fun `devices expose new logic types`() {
        val sensor = DeviceDataRegistry.devices["StructureGasSensor"]!!
        assertEquals("RatioOzone", sensor.logicInfo.properties[292]?.name)
    }

    @Test
    fun `lb with batch mode Count returns the number of devices`() {
        val prefabHash = Device.properties["PrefabHash"]!!
        val setting = Device.properties["Setting"]!!
        simulate {
            setup {
                addDevice(1L, mapOf(prefabHash to 100.0, setting to 10.0))
                addDevice(2L, mapOf(prefabHash to 100.0, setting to 20.0))
            }
            exec("lb", reg("r0"), num(100), num(setting), num(Constants.get("Count")!!.value))
            exec("lb", reg("r1"), num(999), num(setting), num(Constants.get("Count")!!.value))
            assert {
                register("r0", 2.0)
                register("r1", 0.0)
            }
        }
    }
}
