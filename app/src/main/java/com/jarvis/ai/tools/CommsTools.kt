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
        if (allowed) "${contact.name} ko call laga raha hoon."
        else "Call permission nahi hai, isliye dialer khola. Call button aap dabao."
    } catch (e: Exception) {
        "Call nahi lag paya."
    }

    fun dial(context: Context, number: String): String = try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        "Dialer khola. Call button aap dabao."
    } catch (e: Exception) {
        "Dialer nahi khul paya."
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

    fun whatsApp(context: Context, contact: Contact, message: String): String {
        val text = if (message.isEmpty()) "" else "?text=" + Uri.encode(message)
        val link = Uri.parse("https://wa.me/${international(contact.number)}$text")
        val opened = openWhatsApp(context, Intent(Intent.ACTION_VIEW, link))
        return when {
            !opened -> "WhatsApp nahi khul paya. Kya ye installed hai?"
            message.isEmpty() -> "${contact.name} ki WhatsApp chat khol di."
            else -> "${contact.name} ki chat mein message likh diya. Bheja NAHI hai, Send aap dabao."
        }
    }

    fun share(context: Context, file: Uri, mimeType: String): String {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (openWhatsApp(context, send)) {
            "WhatsApp khola. Chat chuno aur Send aap dabao."
        } else {
            "WhatsApp nahi khul paya."
        }
    }

    private fun openWhatsApp(context: Context, intent: Intent): Boolean =
        whatsAppPackages.any { name ->
            try {
                context.startActivity(intent.setPackage(name))
                true
            } catch (e: Exception) {
                false
            }
        }
}
