package com.v2ray.ang.ui.mobile.main

import com.v2ray.ang.ui.mobile.main.component.ControlPanel
import com.v2ray.ang.ui.mobile.main.component.PanelAction
import com.v2ray.ang.ui.mobile.main.component.PanelMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ControlPanelTest {
    @Test
    fun presetsAndUnknownDataHaveStableSides() {
        assertEquals(PanelAction.Subscription to PanelAction.Ping, ControlPanel.decode(null).sides)
        assertEquals(ControlPanel(), ControlPanel.decode("unknown:Pause:Doctor"))
        assertEquals(PanelAction.Ping to PanelAction.Subscription, ControlPanel(PanelMode.Mirrored).sides)
    }

    @Test
    fun customChoicesSurviveSerializationAndPresetChanges() {
        val custom = ControlPanel(PanelMode.Custom, PanelAction.Reconnect, PanelAction.Doctor)
        assertEquals(custom, ControlPanel.decode(custom.encode()))
        assertEquals(custom, ControlPanel.decode(custom.copy(mode = PanelMode.Mirrored).encode()).copy(mode = PanelMode.Custom))
        assertEquals(PanelAction.Subscription to PanelAction.Pause, ControlPanel.decode("Custom:unknown:Pause").sides)
    }
}
