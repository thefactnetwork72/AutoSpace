package com.myspace.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.myspace.app.ui.MySpaceRoot
import com.myspace.app.ui.theme.MySpaceTheme
import com.myspace.app.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MySpaceTheme {
                MySpaceRoot(viewModel = viewModel, onExit = { finish() })
            }
        }
    }
}
