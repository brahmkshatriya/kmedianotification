@file:OptIn(ExperimentalForeignApi::class)
package dev.brahmkshatriya.kmedianotification
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSData
import platform.MediaPlayer.MPMediaItemArtwork
import platform.AppKit.NSImage
internal fun createAppleArtwork(data: NSData): MPMediaItemArtwork? = NSImage(data = data)?.let { image ->
    MPMediaItemArtwork(boundsSize = image.size, requestHandler = { image as objcnames.classes.NSImage })
}
