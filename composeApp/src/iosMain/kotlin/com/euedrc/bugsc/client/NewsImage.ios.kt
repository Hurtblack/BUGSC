@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlinx.cinterop.*
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.*
import platform.CoreGraphics.*
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSURL
import platform.ImageIO.*

internal actual fun platformIsNewsImageUrl(candidate: String): Boolean {
    val url = NSURL.URLWithString(candidate) ?: return false
    return url.scheme.equals("https", ignoreCase = true) && !url.host.isNullOrBlank() &&
        url.user == null && url.password == null &&
        !candidate.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }.contains('@')
}

private inline fun <T : CPointed, R> CPointer<T>?.useCreated(block: (CPointer<T>) -> R): R {
    val ref = this ?: throw NewsImageException(NewsImageError.InvalidImage)
    return try { block(ref) } finally { CFRelease(ref) }
}

private fun imageOptions() = CFDictionaryCreateMutable(
    null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr,
)

internal actual suspend fun platformDecodeNewsImage(bytes: ByteArray, targetPixels: Int): ImageBitmap =
    decodeNewsImageOnWorker(bytes, targetPixels) {
        val data = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.toLong()) }
        data.useCreated { encoded ->
            imageOptions().useCreated { options ->
                CFDictionarySetValue(options, kCGImageSourceShouldCache, kCFBooleanFalse)
                CGImageSourceCreateWithData(encoded, options).useCreated { source ->
                    val type = CGImageSourceGetType(source) ?: throw NewsImageException(NewsImageError.InvalidImage)
                    val format = CFBridgingRelease(CFRetain(type)) as? String
                    if (format !in setOf("public.png", "public.jpeg", "com.compuserve.gif", "org.webmproject.webp")) {
                        throw NewsImageException(NewsImageError.InvalidImage)
                    }
                    val edge = CGImageSourceCopyPropertiesAtIndex(source, 0u, options).useCreated { properties ->
                        val width = properties.number(kCGImagePropertyPixelWidth)
                        val height = properties.number(kCGImagePropertyPixelHeight)
                        checkNewsImageSource(width, height)
                        minOf(targetPixels, maxOf(width, height).toInt())
                    }
                    decodeThumbnail(source, edge)
                }
            }
        }
    }

private fun CFDictionaryRef.number(key: CFStringRef?): Long = memScoped {
    val number = CFDictionaryGetValue(this@number, key) ?: throw NewsImageException(NewsImageError.InvalidImage)
    val value = alloc<LongVar>()
    if (CFGetTypeID(number) != CFNumberGetTypeID() ||
        !CFNumberGetValue(number.reinterpret(), kCFNumberSInt64Type, value.ptr)
    ) throw NewsImageException(NewsImageError.InvalidImage)
    value.value
}

private fun decodeThumbnail(source: CGImageSourceRef, edge: Int): ImageBitmap = memScoped {
    val maximum = alloc<IntVar>()
    maximum.value = edge
    imageOptions().useCreated { options ->
        CFNumberCreate(null, kCFNumberSInt32Type, maximum.ptr).useCreated { size ->
            CFDictionarySetValue(options, kCGImageSourceThumbnailMaxPixelSize, size)
        }
        CFDictionarySetValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
        CFDictionarySetValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
        CFDictionarySetValue(options, kCGImageSourceShouldCacheImmediately, kCFBooleanTrue)
        CFDictionarySetValue(options, kCGImageSourceShouldAllowFloat, kCFBooleanFalse)
        CGImageSourceCreateThumbnailAtIndex(source, 0u, options).useCreated { thumbnail ->
            val width = CGImageGetWidth(thumbnail).toLong()
            val height = CGImageGetHeight(thumbnail).toLong()
            checkNewsImageOutput(width, height, edge)
            // ImageIO may return e.g. a 16-bit image with padded rows. Bound the
            // native raster before adding the 4-byte RGBA staging and output copies.
            val nativeStride = CGImageGetBytesPerRow(thumbnail).toLong()
            if (nativeStride !in 1..(width * 8 + 256)) throw NewsImageException(NewsImageError.TooLarge)
            thumbnail.toRgbaBitmap(width.toInt(), height.toInt())
        }
    }
}

private fun CGImageRef.toRgbaBitmap(width: Int, height: Int): ImageBitmap {
    val stride = width * 4
    val pixels = ByteArray((stride.toLong() * height).toInt())
    CGColorSpaceCreateWithName(kCGColorSpaceSRGB).useCreated { colorSpace ->
        pixels.usePinned { pinned ->
            val flags = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
            CGBitmapContextCreate(
                pinned.addressOf(0), width.toULong(), height.toULong(), 8u, stride.toULong(), colorSpace, flags,
            ).useCreated { context ->
                CGContextDrawImage(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), this)
            }
        }
    }
    val bitmap = Bitmap()
    try {
        val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
        if (!bitmap.installPixels(info, pixels, stride)) throw NewsImageException(NewsImageError.InvalidImage)
        return bitmap.setImmutable().asComposeImageBitmap()
    } catch (failure: Throwable) {
        bitmap.close()
        throw failure
    }
}
