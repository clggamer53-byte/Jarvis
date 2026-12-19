package com.jarvis.ai.tools

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Calls and WhatsApp. These run only after the user has confirmed on screen. */
object CommsTools {
    private val whatsAppPackages = listOf("com.whatsapp", "com.whatsapp.w4b")

    fun call(context: Context, contact: Contact, allowed: Boolean): String = try {
        val action = if (allowed) Intent.ACTION_CALL else Intent.ACTION_DIAL
        context.startActivity(Intent(action, Uri.fromParts("tel", contact.number, null)))
        if (allowed) "Calling ${contact.name}."
        else "No call permission, so I opened the dialer. Press the call button yourself."
    } catch (e: Exception) {
        "The call could not be started."
    }

    fun dial(context: Context, number: String): String = try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        "Dialer opened. Press the call button yourself."
    } catch (e: Exception) {
        "The dialer could not be opened."
    }

    /** WhatsApp needs the country code. A plain 10-digit number is treated as Indian. */
    fun international(number: String): String {
        val digits = number.filter(Char::isDigit)
        return when {
            number.trim().startsWith("+") -> digits
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91" + digits.drop(1)
            else -> digits
        }
    }

    /** A ready WhatsApp chat intent with the message typed in, or null if WhatsApp is not installed. */
    fun whatsAppIntent(context: Context, contact: Contact, message: String): Intent? {
        val text = if (message.isEmpty()) "" else "?text=" + Uri.encode(message)
        val link = Uri.parse("https://wa.me/${international(contact.number)}$text")
        val pkg = whatsAppPackages.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null } ?: return null
        return Intent(Intent.ACTION_VIEW, link).setPackage(pkg)
    }

    fun whatsApp(context: Context, contact: Contact, message: String): String {
        val text = if (message.isEmpty()) "" else "?text=" + Uri.encode(message)
        val link = Uri.parse("https://wa.me/${international(contact.number)}$text")
        val opened = openWhatsApp(context, Intent(Intent.ACTION_VIEW, link))
        return when {
            !opened -> "WhatsApp could not be opened. Is it installed?"
            message.isEmpty() -> "Opened the WhatsApp chat with ${contact.name}."
            else -> "Message typed in the chat with ${contact.name}. It is NOT sent yet. Press Send yourself."
        }
    }

    fun share(context: Context, file: Uri, mimeType: String): String {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (openWhatsApp(context, send)) {
            "WhatsApp opened. Choose the chat and press Send yourself."
        } else {
            "WhatsApp could not be opened."
        }
    }

    /** Opens the YouTube app with a chosen video. You add the title and publish there. */
    fun shareToYouTube(context: Context, file: Uri, mimeType: String): String {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (openIn(listOf("com.google.android.youtube"), context, send)) {
            "YouTube opened. Paste the title and description, then publish it yourself."
        } else {
            "The YouTube app could not be opened. Is it installed?"
        }
    }

    private fun openWhatsApp(context: Context, intent: Intent): Boolean = openIn(whatsAppPackages, context, intent)

    private fun openIn(packages: List<String>, context: Context, intent: Intent): Boolean =
        packages.any { name ->
            try {
                context.startActivity(intent.setPackage(name))
                true
            } catch (e: Exception) {
                false
            }
        }
}
