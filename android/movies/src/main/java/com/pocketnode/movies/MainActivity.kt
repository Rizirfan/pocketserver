package com.pocketnode.movies

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketnode.core.ui.theme.AppThemeMode
import com.pocketnode.core.ui.theme.PocketNodeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PocketNodeTheme(mode = AppThemeMode.DARK) {
                val vm: MoviesViewModel = viewModel()
                MoviesAppScreen(vm)
            }
        }
    }
}
