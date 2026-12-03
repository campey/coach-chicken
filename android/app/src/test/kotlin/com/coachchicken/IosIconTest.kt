package com.coachchicken

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.junit.Rule
import org.junit.Test

/**
 * The iOS app icon, from the same layers as Android's adaptive icon: 1024 x 1024 px, full bleed (iOS applies its own rounded
 * mask), showing the middle 90 of the layers' 108 units (a margin for iOS's rounded corners). `tools/make_ios_icon.sh` copies it into the iOS app.
 */
class IosIconTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 1024, xdpi = 160, ydpi = 160, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Test fun iosAppIcon() {
        paparazzi.snapshot {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.requiredSize((1024 * 108 / 90).dp)) {
                    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
                }
            }
        }
    }
}
