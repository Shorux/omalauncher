package dev.omalauncher

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import dev.omalauncher.widgets.AppWidgets
import dev.omalauncher.widgets.Cell
import dev.omalauncher.widgets.WidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Fork: another app's widget taken off home comes back whole, and is given back to Android once it can't. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AppWidgetsTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val layout = WidgetLayout(context)
    private val given = mutableListOf<Int>()

    private fun widgets() = AppWidgets(context, layout) { _, id -> given += id }

    private fun bound(vararg ids: Int) {
        val info = AppWidgetProviderInfo().apply { provider = ComponentName("com.example", "Clock") }
        for (id in ids) shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(id, info)
    }

    private fun three() =
        widgets().apply {
            bound(1, 2, 3)
            for (id in 1..3) add(id, page = id)
        }

    @Test fun oneBroughtBackIsAsItWas() {
        val all = three()
        val before = all.items.toList()
        val key = before[1].key
        layout.set(key, Cell(1, 2, 2, 2))
        val places = layout.places(setOf(key))
        all.setAside(key)
        layout.remove(key)
        assertEquals(listOf(1, 3), all.items.map { it.id })
        assertTrue(all.takeBack())
        layout.putBack(places)
        assertEquals(before, all.items.toList())
        assertEquals(Cell(1, 2, 2, 2), layout.cell(key))
        all.dropAside()
        assertEquals(emptyList<Int>(), given)
        assertEquals(before, widgets().items.toList())
        assertEquals("nor after a restart", emptyList<Int>(), given)
    }

    @Test fun oneNotBroughtBackIsGivenToAndroidOnce() {
        val all = three()
        all.setAside(all.items[0].key)
        assertEquals(emptyList<Int>(), given)
        all.dropAside()
        all.dropAside()
        assertEquals(listOf(1), given)
        assertFalse(all.takeBack())
    }

    @Test fun theNextOneTakenOffGivesBackTheOneBefore() {
        val all = three()
        all.setAside(all.items[0].key)
        all.setAside(all.items[0].key)
        assertEquals(listOf(1), given)
        assertTrue(all.takeBack())
        assertEquals(listOf(2, 3), all.items.map { it.id })
    }

    @Test fun oneLeftAsideWhenTheLauncherEndedIsGivenBackAtTheStart() {
        three().apply { setAside(items[2].key) }
        assertEquals(listOf(1, 2), widgets().items.map { it.id })
        assertEquals(listOf(3), given)
    }
}
