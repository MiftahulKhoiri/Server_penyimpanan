package id.serverpenyimpanan.android.ui.common

import kotlinx.coroutines.flow.MutableStateFlow

/** Tujuan layar dari luar aplikasi (mis. notifikasi pembaruan), dibaca lalu dikosongkan oleh navigasi. */
object DeepLinks {
    val pending = MutableStateFlow<String?>(null)
}
