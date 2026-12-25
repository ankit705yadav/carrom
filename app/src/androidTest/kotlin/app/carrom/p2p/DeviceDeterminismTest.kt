package app.carrom.p2p

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import carrom.core.match.DeterminismCheck
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the same 500 shots the unit test runs on the build machine and expects
 * the same number. Network play depends on this: only the shot is sent, so
 * every device has to compute the identical board from it.
 *
 * Worth running on each new kind of device, an ARM phone above all:
 * `./gradlew :app:connectedDebugAndroidTest`
 */
@RunWith(AndroidJUnit4::class)
class DeviceDeterminismTest {

    @Test
    fun thisDeviceComputesTheGoldenValue() {
        val started = System.nanoTime()
        val actual = DeterminismCheck.run()
        val ms = (System.nanoTime() - started) / 1_000_000
        val abi = Build.SUPPORTED_ABIS.firstOrNull()
        Log.i("CARROM_TEST", "determinism abi=$abi sdk=${Build.VERSION.SDK_INT} value=$actual golden=${DeterminismCheck.GOLDEN} ms=$ms")
        assertEquals("This device ($abi) simulates differently from the build machine", DeterminismCheck.GOLDEN, actual)
    }
}
