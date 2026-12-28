package ir.raha.netmonitor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IdentityTest {
    @Test fun trustDependsOnCurrentIdentity() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val pkg=ctx.packageName
        val uid=android.os.Process.myUid()
        val prefs=Watch.prefs(ctx)
        val app=AppTraffic(uid,"test",0,0,0,0,packageIds=listOf(pkg))
        try {
            val id=requireNotNull(Watch.identity(ctx,pkg,uid))
            prefs.edit().putString(pkg,id).commit()
            assertTrue(Watch.trusted(ctx,app))
            assertFalse(Watch.trusted(ctx,app.copy(packageIds=listOf(pkg,"shared"))))
            assertNull(Watch.identity(ctx,pkg,uid+1))
            prefs.edit().putString(pkg,id+"changed").commit()
            assertFalse(Watch.trusted(ctx,app))
        } finally {prefs.edit().remove(pkg).commit()}
    }
}
