package delta2.system.delta2system

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ConsentDeviceTest {
    @Test fun bothOrdersRequireConsentAndCancelKeepsSharingOff() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        require(context.packageName.endsWith(".qa"))
        val vault = BotVault(context)
        check(vault.load() == null)
        // Invalid by construction. TelegramApi rejects this token before network access.
        vault.save(BotLink("invalid", "TestBot", Recipient(1234, "TestChat")), false)
        val ui = instrumentation.uiAutomation
        fun find(node: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            node ?: return null
            if (predicate(node)) return node
            for (i in 0 until node.childCount) find(node.getChild(i), predicate)?.let { return it }
            return null
        }
        fun waitFor(label: String, predicate: () -> Boolean) {
            val end = SystemClock.elapsedRealtime() + 30000
            while (!predicate()) {
                check(SystemClock.elapsedRealtime() < end) { label }
                SystemClock.sleep(200)
            }
        }
        fun node(id: Int): AccessibilityNodeInfo {
            val label = context.getString(id)
            var match: AccessibilityNodeInfo? = null
            waitFor(label) {
                match = find(ui.rootInActiveWindow) {
                    it.text?.toString() == label || it.contentDescription?.toString() == label
                }
                match != null
            }
            return checkNotNull(match)
        }
        fun tap(id: Int) {
            val item = node(id)
            val target = generateSequence(item) { it.parent }.firstOrNull { it.isClickable }
                ?: if (id == R.string.background_mode) find(item.parent) { it.isCheckable && it.isClickable } else null
            check(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { context.getString(id) }
            SystemClock.sleep(500)
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                lateinit var activity: MainActivity
                screen.onActivity { activity = it }
                fun awaitState(label: String, condition: (CameraService) -> Boolean) {
                    waitFor(label) {
                        var ready = false
                        instrumentation.runOnMainSync { ready = activity.monitor?.let(condition) == true }
                        ready
                    }
                }
                awaitState("preview") { it.session.streaming && !it.bot.busy }
                tap(R.string.background_mode)
                node(R.string.consent_background)
                tap(android.R.string.cancel)
                awaitState("cancel") { !it.background }
                tap(R.string.background_mode)
                tap(R.string.boot_enable)
                awaitState("background") { it.background }
                tap(R.string.bot_title)
                tap(R.string.bot_auto)
                tap(android.R.string.cancel)
                awaitState("auto cancelled") { !it.bot.enabled }
                tap(R.string.bot_auto)
                tap(R.string.boot_enable)
                awaitState("auto enabled") { it.bot.enabled && !it.bot.busy }
                tap(R.string.remote_control)
                tap(android.R.string.cancel)
                awaitState("control cancelled") { !it.bot.control }
                tap(R.string.bot_close)
                tap(R.string.background_mode)
                awaitState("foreground") { !it.background }
                tap(R.string.background_mode)
                waitFor("recipient in disclosure") {
                    find(ui.rootInActiveWindow) { it.text?.contains("TestChat") == true } != null
                }
                tap(android.R.string.cancel)
                awaitState("stays off") { !it.background }
            }
        } finally {
            vault.clear()
        }
    }
}
