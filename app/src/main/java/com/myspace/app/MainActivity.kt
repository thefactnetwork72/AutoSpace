package com.myspace.app

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.myspace.app.ui.MySpaceRoot
import com.myspace.app.ui.theme.MySpaceTheme
import com.myspace.app.ui.MainViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

private const val PASSCODE_CONFIG_URL =
    "https://raw.githubusercontent.com/thefactnetwork72/AutoSpace/main/config/passcode.json"

private val passcodeHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
}

private suspend fun fetchRequiredPasscode(): String? = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder()
            .url(PASSCODE_CONFIG_URL)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "AutoSpace-Android")
            .build()
        passcodeHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val value = JSONObject(response.body?.string().orEmpty()).optString("passcode")
            value.takeIf { it.matches(Regex("[0-9]{4}")) }
        }
    }.getOrNull()
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        } else if (Build.VERSION.SDK_INT in 23..28 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1002)
        }
        setContent {
            MySpaceTheme {
                var requiredPasscode by remember { mutableStateOf<String?>(null) }
                var enteredPasscode by remember { mutableStateOf("") }
                var unlocked by remember { mutableStateOf(false) }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf<String?>(null) }

                suspend fun loadPasscode() {
                    loading = true
                    error = null
                    requiredPasscode = fetchRequiredPasscode()
                    loading = false
                    if (requiredPasscode == null) {
                        error = "Unable to load access code. Check your internet connection and retry."
                    } else {
                        // Keep only a fingerprint, not the passcode itself.
                        // Recheck the repository value on every launch.
                        val fingerprint = MessageDigest.getInstance("SHA-256")
                            .digest(requiredPasscode!!.toByteArray(Charsets.UTF_8))
                            .joinToString("") { "%02x".format(it) }
                        val savedFingerprint = getSharedPreferences("access_gate", MODE_PRIVATE)
                            .getString("unlocked_passcode_fingerprint", null)
                        unlocked = savedFingerprint == fingerprint
                        if (!unlocked) enteredPasscode = ""
                    }
                }

                LaunchedEffect(Unit) { loadPasscode() }

                if (unlocked) {
                    MySpaceRoot(viewModel = viewModel, onExit = { finish() })
                } else {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("AutoSpace", style = MaterialTheme.typography.headlineLarge)
                            Spacer(Modifier.height(12.dp))
                            Text("Enter 4-digit passcode to unlock", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(24.dp))
                            if (loading) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text("Checking access…")
                            } else if (requiredPasscode == null) {
                                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { lifecycleScope.launch { loadPasscode() } }) {
                                    Text("Retry")
                                }
                            } else {
                                OutlinedTextField(
                                    value = enteredPasscode,
                                    onValueChange = { value ->
                                        enteredPasscode = value.filter(Char::isDigit).take(4)
                                        error = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("4-digit passcode") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        if (enteredPasscode == requiredPasscode) {
                                            val fingerprint = MessageDigest.getInstance("SHA-256")
                                                .digest(requiredPasscode!!.toByteArray(Charsets.UTF_8))
                                                .joinToString("") { "%02x".format(it) }
                                            getSharedPreferences("access_gate", MODE_PRIVATE)
                                                .edit()
                                                .putString("unlocked_passcode_fingerprint", fingerprint)
                                                .apply()
                                            unlocked = true
                                        } else {
                                            enteredPasscode = ""
                                            error = "Incorrect passcode. Try again."
                                        }
                                    },
                                    enabled = enteredPasscode.length == 4,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Unlock")
                                }
                                error?.let {
                                    Spacer(Modifier.height(12.dp))
                                    Text(it, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
