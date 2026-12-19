package delta2.system.delta2system

import org.junit.Assert.assertEquals
import org.junit.Test

class BootPolicyTest {
    @Test fun noStartWithoutUserChoiceAndPermissions() {
        for (sdk in 26..36) {
            assertEquals(BootAction.NONE, bootAction(sdk, false, true, true))
            assertEquals(BootAction.NONE, bootAction(sdk, true, false, true))
            assertEquals(BootAction.NONE, bootAction(sdk, true, true, false))
        }
    }

    @Test fun backgroundCameraRequiresInteractionFromAndroidEleven() {
        for (sdk in 26..29) assertEquals(BootAction.START, bootAction(sdk, true, true, true))
        for (sdk in 30..36) assertEquals(BootAction.PROMPT, bootAction(sdk, true, true, true))
    }
}
