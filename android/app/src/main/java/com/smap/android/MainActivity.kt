package com.smap.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.theme.SMapTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SMapTheme(mapOverlay = true) {
                Surface {
                    AppEntry()
                }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun AppEntry() {
    Text(text = stringResource(R.string.app_name))
}
