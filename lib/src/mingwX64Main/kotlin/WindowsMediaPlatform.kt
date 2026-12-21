@file:OptIn(ExperimentalForeignApi::class)
package dev.brahmkshatriya.kmedianotification

import dev.brahmkshatriya.kmedianotification.interop.kmedia_windows_last_error
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString

/** Null uses the process's visible top-level window. Prefer an explicit HWND for multi-window apps. */
public fun MediaPlatform.Companion.windows(windowHandle: COpaquePointer? = null): MediaPlatform =
    nativeDesktopPlatform("SMTC", null, "", windowHandle, readWindowsError = { kmedia_windows_last_error()?.toKString() })

public actual fun MediaPlatform.Companion.desktop(configure: DesktopMediaConfig.() -> Unit): MediaPlatform {
    val config = DesktopMediaConfig().apply(configure)
    return windows(config.windowsHandle?.toCPointer<CPointed>())
}
