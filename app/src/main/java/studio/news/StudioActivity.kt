package studio.news

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope

class StudioActivity : ComponentActivity() {
    val rig by lazy { CameraRig(this) }
    var pushId by mutableStateOf<String?>(null)
    var permissionEpoch by mutableIntStateOf(0)
    var account by mutableStateOf("")
    private var afterGrant: (() -> Unit)? = null
    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissionEpoch++
            if (it.values.all { granted -> granted }) afterGrant?.invoke()
            else tell("Permission declined. You can enable it when you are ready.")
            afterGrant = null
        }
    private val options by lazy {
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DRIVE_SCOPE))
            .build()
    }
    private val signIn =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            runCatching {
                    val signed =
                        GoogleSignIn.getSignedInAccountFromIntent(result.data)
                            .getResult(ApiException::class.java)
                    require(GoogleSignIn.hasPermissions(signed, Scope(DRIVE_SCOPE)))
                    requireNotNull(signed.email)
                }
                .onSuccess { email ->
                    if (account.isNotEmpty() && !account.equals(email, true)) {
                        tell("Choose $account to keep this studio connected to its original Drive.")
                    } else {
                        account = email
                        studio.prefs.edit().putString("account", email).apply()
                        Jobs.restore(this)
                        Jobs.sync(this)
                        Jobs.token(this)
                        tell("Connected to $email")
                    }
                }
                .onFailure {
                    tell(
                        "Google sign-in did not finish. Check the account, OAuth setup and signing fingerprint."
                    )
                }
        }

    fun connect() {
        if (!BuildConfig.CLOUD_CONFIGURED)
            return tell("This build needs the Firebase configuration to connect to Google.")
        val client = GoogleSignIn.getClient(this, options)
        client.signOut().addOnCompleteListener { signIn.launch(client.signInIntent) }
    }

    fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    fun ask(required: List<String>, after: () -> Unit = {}) {
        val missing = required.filterNot(::granted)
        if (missing.isEmpty()) {
            after()
            return
        }
        if (
            missing.any {
                studio.prefs.getBoolean("asked.$it", false) &&
                    !shouldShowRequestPermissionRationale(it)
            }
        ) {
            tell("Enable the requested permission in app settings, then return.")
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"),
                )
            )
            return
        }
        missing.forEach { studio.prefs.edit().putBoolean("asked.$it", true).apply() }
        afterGrant = after
        permissions.launch(missing.toTypedArray())
    }

    fun cameraAccess(after: () -> Unit = {}) =
        ask(listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), after)

    fun alerts() {
        if (Build.VERSION.SDK_INT >= 33) ask(listOf(Manifest.permission.POST_NOTIFICATIONS))
        else tell("Assignment alerts are enabled in system notification settings.")
    }

    fun tell(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    }

    private fun route(i: Intent?) {
        i?.data
            ?.takeIf { it.scheme == "newsdesk" && it.host == "assignment" }
            ?.lastPathSegment
            ?.let {
                pushId = it
                Jobs.sync(this)
            }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        account = studio.prefs.getString("account", "").orEmpty()
        route(intent)
        setContent { NewsTheme { Studio(this) } }
    }

    override fun onResume() {
        super.onResume()
        permissionEpoch++
        Jobs.sync(this)
    }

    override fun onStop() {
        rig.stop()
        super.onStop()
    }
}
