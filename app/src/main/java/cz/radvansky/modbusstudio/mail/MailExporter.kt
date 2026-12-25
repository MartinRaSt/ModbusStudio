// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/mail/MailExporter.kt
package cz.radvansky.modbusstudio.mail

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import cz.radvansky.modbusstudio.model.SmtpConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties
import javax.mail.*
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart

object MailExporter {

    /** Offers all apps that can take the file. */
    fun share(context: Context, attachment: File, subject: String, body: String, to: String) =
        context.startActivity(Intent.createChooser(message(context, attachment, subject, body, to), null))

    /** Opens a new message in the mail app, the user sends it there. Throws ActivityNotFoundException when there is no mail app. */
    fun openMailApp(context: Context, attachment: File, subject: String, body: String, to: String) =
        context.startActivity(message(context, attachment, subject, body, to).apply {
            // With a type Android would find no app for mailto:, the mail app asks for the type of the file itself
            type = null
            // Only mail apps accept mailto:, which itself cannot carry an attachment
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        })

    private fun message(context: Context, attachment: File, subject: String, body: String, to: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", attachment)
        val mime = if (attachment.extension.equals("png", true)) "image/png" else "text/csv"
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun sendViaSmtp(cfg: SmtpConfig, attachment: File, subject: String, body: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(cfg.host.isNotBlank() && cfg.toAddress.isNotBlank()) { "Missing SMTP host or recipient" }
                val props = Properties().apply {
                    put("mail.smtp.host", cfg.host)
                    put("mail.smtp.port", cfg.port.toString())
                    put("mail.smtp.auth", cfg.username.isNotBlank().toString())
                    if (cfg.useStartTls) {
                        put("mail.smtp.starttls.enable", "true")
                        // Without this the password could be sent unencrypted
                        put("mail.smtp.starttls.required", "true")
                    }
                    else put("mail.smtp.ssl.enable", "true")
                    put("mail.smtp.ssl.checkserveridentity", "true")
                    for (key in listOf("connectiontimeout", "timeout", "writetimeout")) put("mail.smtp.$key", "20000")
                }
                val session = Session.getInstance(props, object : Authenticator() {
                    override fun getPasswordAuthentication() = PasswordAuthentication(cfg.username, cfg.password)
                })
                val msg = MimeMessage(session).apply {
                    setFrom(InternetAddress(cfg.fromAddress.ifBlank { cfg.username }))
                    setRecipients(Message.RecipientType.TO, InternetAddress.parse(cfg.toAddress))
                    setSubject(subject)
                    val textPart = MimeBodyPart().apply { setText(body) }
                    val filePart = MimeBodyPart().apply { attachFile(attachment) }
                    setContent(MimeMultipart().apply { addBodyPart(textPart); addBodyPart(filePart) })
                }
                Transport.send(msg)
            }
        }
}