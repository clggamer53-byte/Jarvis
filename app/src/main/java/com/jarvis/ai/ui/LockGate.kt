package com.jarvis.ai.ui

import android.content.Context
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jarvis.ai.data.Prefs

private const val AUTH = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** True if the phone has a fingerprint, face or screen lock set up. */
fun canAuthenticate(context: Context) =
    BiometricManager.from(context).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

fun authenticate(activity: FragmentActivity, onSuccess: () -> Unit, onFailure: (String) -> Unit) {
    val prompt = BiometricPrompt(
        activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFailure(errString.toString())
        }
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock JARVIS")
            .setAllowedAuthenticators(AUTH)
            .build()
    )
}

/** Shows [content] only after the user unlocks, when App lock is on. */
@Composable
fun LockGate(activity: FragmentActivity, prefs: Prefs, content: @Composable () -> Unit) {
    var unlocked by remember { mutableStateOf(!prefs.appLock) }
    var message by remember { mutableStateOf("") }
    var leftAt by remember { mutableLongStateOf(0L) }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { leftAt = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        // Picking a file leaves the app for a moment, so only lock after 30 seconds away.
        if (prefs.appLock && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > 30_000) unlocked = false
        leftAt = 0L
    }

    fun ask() = authenticate(activity, onSuccess = { unlocked = true; message = "" }, onFailure = { message = it })
    LaunchedEffect(unlocked) { if (!unlocked) ask() }

    if (unlocked) {
        content()
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("JARVIS AI is locked", color = JarvisBlue, fontSize = 24.sp)
            if (message.isNotEmpty()) Text(message, color = androidx.compose.ui.graphics.Color.Gray)
            Button(onClick = { ask() }, modifier = Modifier.padding(top = 16.dp)) { Text("Unlock") }
        }
    }
}
