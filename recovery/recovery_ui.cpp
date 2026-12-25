/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include <minui/minui.h>
#include <recovery_ui/device.h>
#include <recovery_ui/screen_ui.h>

namespace {

// Replaces the purple shades left in the default theme with the blue used by the rest of it.
class XiaomiRecoveryUI : public ScreenRecoveryUI {
  protected:
    void SetColor(UIElement e) const override {
        if (!fastbootd_logo_enabled_) {
            if (e == UIElement::MENU_BG) {
                gr_color(0, 19, 51, 255);
                return;
            }
            if (e == UIElement::BATTERY_LOW) {
                gr_color(0xfd, 0x35, 0x35, 255);
                return;
            }
        }
        ScreenRecoveryUI::SetColor(e);
    }
};

}  // namespace

Device* make_device() {
    return new Device(new XiaomiRecoveryUI);
}
