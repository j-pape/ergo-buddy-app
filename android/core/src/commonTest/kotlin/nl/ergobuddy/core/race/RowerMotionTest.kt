package nl.ergobuddy.core.race

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RowerMotionTest {
    private val j = FloatArray(RowerMotion.JOINTS)
    private fun dist(a: Int, b: Int) = hypot((j[a] - j[b]).toDouble(), (j[a + 1] - j[b + 1]).toDouble())

    @Test fun theBonesKeepTheirLengthInEveryPhaseAtEveryRate() {
        for (rate in listOf(16.0, 20.0, 24.0, 28.0, 32.0, 40.0)) for (i in 0..200) {
            RowerMotion.pose(i / 200.0, rate, j)
            assertEquals(24.0, dist(RowerMotion.HIP, RowerMotion.KNEE), 0.05, "thigh at $i rate $rate")
            assertEquals(19.0, dist(RowerMotion.KNEE, RowerMotion.FOOT), 0.05, "shin at $i rate $rate")
            assertEquals(23.5, dist(RowerMotion.HIP, RowerMotion.SHOULDER), 0.05, "torso at $i rate $rate")
            assertEquals(12.0, dist(RowerMotion.SHOULDER, RowerMotion.ELBOW), 0.05, "upper arm at $i rate $rate")
            assertEquals(12.0, dist(RowerMotion.ELBOW, RowerMotion.HAND), 0.05, "forearm at $i rate $rate")
        }
    }

    @Test fun theKneeIsAlwaysAboveTheLineFromTheHipToTheFoot() {
        for (rate in listOf(18.0, 24.0, 32.0)) for (i in 0..200) {
            RowerMotion.pose(i / 200.0, rate, j)
            val hx = j[RowerMotion.HIP]; val hy = j[RowerMotion.HIP + 1]
            val fx = j[RowerMotion.FOOT]; val fy = j[RowerMotion.FOOT + 1]
            val kx = j[RowerMotion.KNEE]; val ky = j[RowerMotion.KNEE + 1]
            val lineY = hy + (fy - hy) * (kx - hx) / (fx - hx)
            assertTrue(ky <= lineY + 0.001, "the knee is below the line at $i rate $rate")
        }
    }

    @Test fun theRecoveryTakesTwiceAsLongAsTheDriveAtTwentyAndAboutAsLongAtThirtyTwo() {
        fun ratio(rate: Double) = (1 - RowerMotion.driveShare(rate)) / RowerMotion.driveShare(rate)
        assertEquals(2.0, ratio(20.0), 0.01)
        assertEquals(1.1, ratio(32.0), 0.05)
    }

    @Test fun theSurgeAveragesToNothingSoTheDistanceStaysTrue() {
        for (rate in listOf(20.0, 26.0, 32.0)) {
            var sum = 0.0
            val n = 4000
            for (i in 0 until n) sum += RowerMotion.surge(i / n.toDouble(), rate)
            assertEquals(0.0, sum / n, 0.01, "rate $rate")
        }
        for (i in 0..100) assertTrue(abs(RowerMotion.surge(i / 100.0, 24.0)) <= 0.5 + 1e-9)
    }

    @Test fun aStoppingRowerFinishesTheStrokeAndSitsStillInThePoseOfTheLogoAndTheRateComesAtTheCatch() {
        val c = RowerMotion.Clock(20.0)
        c.advance(0.1, 20.0, stop = false)
        val before = c.phase
        // a new rate does not change the pace of the stroke that is on; it is taken over at the next catch
        repeat(20) { c.advance(0.05, 30.0, stop = false) }
        assertEquals(20.0, c.rate, 0.0)
        repeat(200) { c.advance(0.05, 30.0, stop = false) }
        assertEquals(30.0, c.rate, 0.0)
        assertTrue(c.phase > before)
        // stop: it comes to rest at the rest phase of its stroke and stays there
        repeat(400) { c.advance(0.05, 30.0, stop = true) }
        assertTrue(c.still)
        assertEquals(RowerMotion.restPhase(30.0), c.phase - kotlin.math.floor(c.phase), 1e-9)
        val rest = c.phase
        c.advance(1.0, 30.0, stop = true)
        assertEquals(rest, c.phase, 0.0)
    }

    private class Case(val phase: Double, val rate: Double, val surge: Double, val joints: FloatArray)

    // computed with roeiertje.js (from the commercial) at these phases and rates: head, shoulder, elbow, hand, hip, knee, foot, toe (x, y)
    private val reference = listOf(
Case(0.0, 18.0, -0.5, floatArrayOf(70.589f, 10.5342f, 67.1652f, 21.1981f, 77.5598f, 27.194f, 87.9544f, 33.19f, 61.48f, 44f, 76.3957f, 25.1978f, 78f, 44.13f, 82f, 48.5f)),
        Case(0.1, 18.0, -0.25458, floatArrayOf(56.2641f, 10.0392f, 53.3645f, 20.8574f, 63.9263f, 26.5539f, 74.488f, 32.2504f, 49.2816f, 44f, 68.9738f, 30.2809f, 78f, 47f, 82f, 48.5f)),
        Case(0.25, 18.0, 0.40279, floatArrayOf(25.1554f, 11.3452f, 26.7823f, 22.4264f, 32.1032f, 33.1823f, 44.0733f, 32.3359f, 36.1006f, 44f, 59.9287f, 41.1326f, 78f, 47f, 82f, 48.5f)),
        Case(0.4, 18.0, 0.45316, floatArrayOf(24.5091f, 11.7932f, 26.4511f, 22.8235f, 24.2357f, 34.6172f, 36.0977f, 32.8028f, 36.6396f, 44f, 60.3137f, 40.0578f, 78f, 47f, 82f, 48.5f)),
        Case(0.55, 18.0, 0.22086, floatArrayOf(34.5087f, 9.7239f, 34.4359f, 20.9237f, 40.5076f, 31.2742f, 52.468f, 32.2487f, 38.878f, 44f, 61.8378f, 37.0109f, 78f, 47f, 82f, 48.5f)),
        Case(0.7, 18.0, -0.09753, floatArrayOf(52.2616f, 9.871f, 49.5866f, 20.7468f, 60.1209f, 26.4939f, 70.6552f, 32.241f, 46.1895f, 44f, 66.7787f, 31.6676f, 78f, 47f, 82f, 48.5f)),
        Case(0.85, 18.0, -0.37886, floatArrayOf(65.7993f, 10.131f, 62.79f, 20.9192f, 73.2609f, 26.7809f, 83.7319f, 32.6426f, 58.3713f, 44f, 74.5045f, 26.2315f, 78f, 44.9072f, 82f, 48.5f)),
        Case(0.97, 18.0, -0.4945, floatArrayOf(70.478f, 10.3823f, 67.1998f, 21.0917f, 77.5818f, 27.1096f, 87.9638f, 33.1274f, 61.9594f, 44f, 76.6934f, 25.0551f, 78f, 44.0102f, 82f, 48.5f)),
        Case(0.0, 20.0, -0.5, floatArrayOf(70.589f, 10.5342f, 67.1652f, 21.1981f, 77.5598f, 27.194f, 87.9544f, 33.19f, 61.48f, 44f, 76.3957f, 25.1978f, 78f, 44.13f, 82f, 48.5f)),
        Case(0.1, 20.0, -0.284, floatArrayOf(57.591f, 10.0581f, 54.6683f, 20.87f, 65.224f, 26.5776f, 75.7798f, 32.2852f, 50.5145f, 44f, 69.8094f, 29.7274f, 78f, 46.8714f, 82f, 48.5f)),
        Case(0.25, 20.0, 0.34375, floatArrayOf(27.786f, 10.5724f, 28.7679f, 21.7292f, 37.7262f, 29.7135f, 49.456f, 32.2457f, 36.2688f, 44f, 60.0504f, 40.7699f, 78f, 47f, 82f, 48.5f)),
        Case(0.4, 20.0, 0.472, floatArrayOf(23.5632f, 12.1622f, 25.743f, 23.148f, 22.8756f, 34.8004f, 34.7225f, 32.8896f, 36.5802f, 44f, 60.2719f, 40.1653f, 78f, 47f, 82f, 48.5f)),
        Case(0.55, 20.0, 0.25178, floatArrayOf(32.9935f, 9.9129f, 33.2208f, 21.1106f, 38.4572f, 31.9078f, 50.4511f, 32.2893f, 38.5429f, 44f, 61.613f, 37.384f, 78f, 47f, 82f, 48.5f)),
        Case(0.7, 20.0, -0.07475, floatArrayOf(51.0014f, 9.7724f, 48.477f, 20.6843f, 58.9925f, 26.4656f, 69.508f, 32.247f, 45.54f, 44f, 66.3288f, 32.0072f, 78f, 47f, 82f, 48.5f)),
        Case(0.85, 20.0, -0.37091, floatArrayOf(65.5065f, 10.1671f, 62.4559f, 20.9436f, 72.9391f, 26.7834f, 83.4223f, 32.6232f, 57.9112f, 44f, 74.2284f, 26.4003f, 78f, 45.0222f, 82f, 48.5f)),
        Case(0.97, 20.0, -0.49411, floatArrayOf(70.4556f, 10.3737f, 67.1859f, 21.0858f, 77.5676f, 27.104f, 87.9494f, 33.1222f, 61.9714f, 44f, 76.7009f, 25.0516f, 78f, 44.0071f, 82f, 48.5f)),
        Case(0.0, 26.0, -0.5, floatArrayOf(70.589f, 10.5342f, 67.1652f, 21.1981f, 77.5598f, 27.194f, 87.9544f, 33.19f, 61.48f, 44f, 76.3957f, 25.1978f, 78f, 44.13f, 82f, 48.5f)),
        Case(0.1, 26.0, -0.34664, floatArrayOf(60.3525f, 10.0407f, 57.4512f, 20.8584f, 67.9702f, 26.6333f, 78.4893f, 32.4082f, 53.3627f, 44f, 71.5153f, 28.3002f, 78f, 46.1593f, 82f, 48.5f)),
        Case(0.25, 26.0, 0.1745, floatArrayOf(35.5098f, 9.4359f, 34.6917f, 20.606f, 45.1847f, 26.428f, 55.6778f, 32.25f, 36.9214f, 44f, 60.5103f, 39.5765f, 78f, 47f, 82f, 48.5f)),
        Case(0.4, 26.0, 0.49968, floatArrayOf(21.5322f, 12.9852f, 24.1902f, 23.8652f, 20.9386f, 35.4163f, 32.6902f, 32.9871f, 36.3079f, 44f, 60.0785f, 40.6896f, 78f, 47f, 82f, 48.5f)),
        Case(0.55, 26.0, 0.34961, floatArrayOf(28.7178f, 10.7173f, 29.8339f, 21.8615f, 31.8628f, 33.6888f, 43.8045f, 32.5076f, 37.7167f, 44f, 61.0553f, 38.4048f, 78f, 47f, 82f, 48.5f)),
        Case(0.7, 26.0, 0.00524, floatArrayOf(46.6138f, 9.5263f, 44.5915f, 20.5422f, 54.6447f, 27.0945f, 65.4808f, 32.25f, 43.1844f, 44f, 64.7217f, 33.4101f, 78f, 47f, 82f, 48.5f)),
        Case(0.85, 26.0, -0.34178, floatArrayOf(64.4005f, 10.3022f, 61.2037f, 21.0363f, 71.731f, 26.796f, 82.2583f, 32.5558f, 56.212f, 44f, 73.213f, 27.0599f, 78f, 45.447f, 82f, 48.5f)),
        Case(0.97, 26.0, -0.49265, floatArrayOf(70.3618f, 10.3438f, 67.1222f, 21.065f, 77.5034f, 27.0842f, 87.8846f, 33.1035f, 62f, 44f, 76.7188f, 25.0432f, 78f, 44f, 82f, 48.5f)),
        Case(0.0, 32.0, -0.5, floatArrayOf(70.589f, 10.5342f, 67.1652f, 21.1981f, 77.5598f, 27.194f, 87.9544f, 33.19f, 61.48f, 44f, 76.3957f, 25.1978f, 78f, 44.13f, 82f, 48.5f)),
        Case(0.1, 32.0, -0.3857, floatArrayOf(62.2135f, 10.0411f, 59.3117f, 20.8587f, 69.8067f, 26.6772f, 80.3017f, 32.4956f, 55.2216f, 44f, 72.6229f, 27.4714f, 78f, 45.6946f, 82f, 48.5f)),
        Case(0.25, 32.0, 0.03944, floatArrayOf(41.8565f, 9.4592f, 40.0478f, 20.5122f, 50.5147f, 26.3811f, 60.9816f, 32.25f, 39.2898f, 44f, 62.1134f, 36.5781f, 78f, 47f, 82f, 48.5f)),
        Case(0.4, 32.0, 0.43308, floatArrayOf(23.8289f, 11.8159f, 25.7861f, 22.8435f, 28.5342f, 34.5246f, 40.3488f, 32.4237f, 36.0162f, 44f, 59.8668f, 41.3266f, 78f, 47f, 82f, 48.5f)),
        Case(0.55, 32.0, 0.44461, floatArrayOf(24.9095f, 11.6527f, 26.7562f, 22.6994f, 24.8535f, 34.5476f, 36.7208f, 32.7677f, 36.6825f, 44f, 60.3438f, 39.9817f, 78f, 47f, 82f, 48.5f)),
        Case(0.7, 32.0, 0.10641, floatArrayOf(40.9818f, 9.3884f, 39.7118f, 20.5162f, 48.4594f, 28.7308f, 59.9322f, 32.2484f, 40.5839f, 44f, 62.9775f, 35.3671f, 78f, 47f, 82f, 48.5f)),
        Case(0.85, 32.0, -0.30175, floatArrayOf(62.7241f, 10.405f, 59.4234f, 21.1076f, 69.9934f, 26.7887f, 80.5634f, 32.4698f, 54.1144f, 44f, 71.9634f, 27.9559f, 78f, 45.9714f, 82f, 48.5f)),
        Case(0.97, 32.0, -0.49058, floatArrayOf(70.2039f, 10.3059f, 67.0033f, 21.0388f, 77.3841f, 27.0586f, 87.765f, 33.0785f, 62f, 44f, 76.7188f, 25.0432f, 78f, 44f, 82f, 48.5f)),
        Case(0.0, 38.0, -0.5, floatArrayOf(70.589f, 10.5342f, 67.1652f, 21.1981f, 77.5598f, 27.194f, 87.9544f, 33.19f, 61.48f, 44f, 76.3957f, 25.1978f, 78f, 44.13f, 82f, 48.5f)),
        Case(0.1, 38.0, -0.38788, floatArrayOf(62.3256f, 10.0422f, 59.4224f, 20.8594f, 69.9163f, 26.6798f, 80.4103f, 32.5002f, 55.3281f, 44f, 72.6863f, 27.4261f, 78f, 45.668f, 82f, 48.5f)),
        Case(0.25, 38.0, 0.03123, floatArrayOf(42.2554f, 9.4725f, 40.3981f, 20.5175f, 50.8664f, 26.3837f, 61.3348f, 32.25f, 39.4925f, 44f, 62.2489f, 36.3744f, 78f, 47f, 82f, 48.5f)),
        Case(0.4, 38.0, 0.42593, floatArrayOf(24.1347f, 11.701f, 26.0145f, 22.7421f, 29.3818f, 34.26f, 41.2367f, 32.3994f, 36.032f, 44f, 59.8785f, 41.2894f, 78f, 47f, 82f, 48.5f)),
        Case(0.55, 38.0, 0.45051, floatArrayOf(24.6348f, 11.7479f, 26.5464f, 22.7836f, 24.4268f, 34.5949f, 36.2905f, 32.7916f, 36.6515f, 44f, 60.322f, 40.0366f, 78f, 47f, 82f, 48.5f)),
        Case(0.7, 38.0, 0.11447, floatArrayOf(40.5205f, 9.3897f, 39.327f, 20.5259f, 47.9073f, 28.9151f, 59.4356f, 32.2467f, 40.4299f, 44f, 62.8747f, 35.5011f, 78f, 47f, 82f, 48.5f)),
        Case(0.85, 38.0, -0.29838, floatArrayOf(62.5725f, 10.4079f, 59.2689f, 21.1096f, 69.8415f, 26.786f, 80.414f, 32.4624f, 53.951f, 44f, 71.866f, 28.0297f, 78f, 46.0123f, 82f, 48.5f)),
        Case(0.97, 38.0, -0.4904, floatArrayOf(70.1912f, 10.3028f, 66.9937f, 21.0367f, 77.3745f, 27.0566f, 87.7553f, 33.0764f, 62f, 44f, 76.7188f, 25.0432f, 78f, 44f, 82f, 48.5f)),
    )

    @Test fun theJointsAreTheOnesOfTheJavaScriptOfTheCommercialAtSeveralPhasesAndRates() {
        for (c in reference) {
            RowerMotion.pose(c.phase, c.rate, j)
            for (i in 0 until RowerMotion.JOINTS) assertEquals(c.joints[i].toDouble(), j[i].toDouble(), 0.002, "joint value $i at phase ${c.phase} rate ${c.rate}")
            assertEquals(c.surge, RowerMotion.surge(c.phase, c.rate), 0.0001, "surge at phase ${c.phase} rate ${c.rate}")
        }
        assertEquals(0.459111, RowerMotion.restPhase(18.0), 0.00001)
        assertEquals(0.477612, RowerMotion.restPhase(20.0), 0.00001)
        assertEquals(0.588619, RowerMotion.restPhase(32.0), 0.00001)
    }
}
