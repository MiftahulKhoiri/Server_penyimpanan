package id.serverpenyimpanan.android.ui.account

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.ProfileUpdate
import id.serverpenyimpanan.android.data.api.UserOut
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.common.ErrorBox
import id.serverpenyimpanan.android.ui.common.Load
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

private const val MAX_AVATAR_BYTES = 15 * 1024 * 1024

class ProfileViewModel(private val app: AppContainer) : ViewModel() {
    var me by mutableStateOf<Load<UserOut>>(Load.Loading)
        private set
    var busy by mutableStateOf(false)
        private set

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            me = try { Load.Ready(apiCall { app.client().api.me() }) } catch (e: ApiException) { Load.Failed(e) }
        }
    }

    private fun update(onDone: (String) -> Unit, ok: String, block: suspend () -> UserOut) {
        busy = true
        viewModelScope.launch {
            val msg = try {
                me = Load.Ready(block())
                ok
            } catch (e: ApiException) {
                e.message ?: "Gagal"
            } catch (e: Exception) {
                e.message ?: "Gagal"
            }
            busy = false
            onDone(msg)
        }
    }

    fun saveName(name: String, onDone: (String) -> Unit) =
        update(onDone, "Nama disimpan") { apiCall { app.client().api.updateProfile(ProfileUpdate(name.trim().ifEmpty { null })) } }

    fun setAvatar(context: Context, uri: Uri, onDone: (String) -> Unit) {
        val ctx = context.applicationContext
        update(onDone, "Foto profil diganti") {
            val bytes = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_AVATAR_BYTES) error("Foto terlalu besar (maks 15 MB)")
                    }
                    out.toByteArray()
                } ?: error("Foto tidak bisa dibuka")
            }
            apiCall { app.client().transferApi.uploadAvatar(bytes.toRequestBody("application/octet-stream".toMediaType())) }
        }
    }

    fun removeAvatar(onDone: (String) -> Unit) =
        update(onDone, "Foto profil dihapus") { apiCall { app.client().api.deleteAvatar() } }
}

/** Foto profil bundar; ikon orang bila belum ada foto. */
@Composable
fun AvatarImage(user: UserOut?, size: Dp, modifier: Modifier = Modifier) {
    val client = LocalContext.current.container.client()
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val version = user?.avatarUpdatedAt
        if (version != null) {
            AsyncImage(
                model = client.avatarUrl(version),
                contentDescription = "Foto profil",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Filled.AccountCircle, null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun ProfileScreen(onBack: () -> Unit, onOpenPassword: () -> Unit) {
    val vm = appViewModel(key = "profile") { ProfileViewModel(it) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setAvatar(context, uri) { context.toast(it) }
    }
    SubScaffold("Profil", onBack) { modifier ->
        when (val me = vm.me) {
            Load.Loading -> LoadingBox(modifier)
            is Load.Failed -> ErrorBox(me.error.message ?: "Gagal memuat profil", onRetry = vm::refresh, modifier = modifier)
            is Load.Ready -> {
                val user = me.data
                var name by remember(user.displayName) { mutableStateOf(user.displayName.orEmpty()) }
                Column(
                    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        AvatarImage(
                            user, 128.dp,
                            Modifier.clickable(enabled = !vm.busy) {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        )
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (vm.busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.CameraAlt, "Ganti foto", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.Center) {
                        TextButton(enabled = !vm.busy, onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("Pilih foto") }
                        if (user.avatarUpdatedAt != null) {
                            TextButton(enabled = !vm.busy, onClick = { vm.removeAvatar { context.toast(it) } }) {
                                Text("Hapus foto", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (it.length <= 64) name = it },
                        label = { Text("Nama tampilan") },
                        placeholder = { Text(user.username) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Username untuk login tetap \"${user.username}\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        enabled = !vm.busy && name.trim() != user.displayName.orEmpty(),
                        onClick = { vm.saveName(name) { context.toast(it) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Simpan nama") }
                    Spacer(Modifier.height(16.dp))
                    ListItem(
                        headlineContent = { Text("Ganti password") },
                        leadingContent = { Icon(Icons.Filled.Lock, null) },
                        modifier = Modifier.clickable(onClick = onOpenPassword),
                    )
                }
            }
        }
    }
}
