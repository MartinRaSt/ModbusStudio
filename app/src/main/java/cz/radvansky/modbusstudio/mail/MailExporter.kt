// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/mail/MailExporter.kt
package cz.radvansky.modbusstudio.mail

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.core.content.FileProvider
import cz.radvansky.modbusstudio.model.SmtpConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import javax.mail.*
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart

object MailExporter {

    fun captureView(activity: Activity, outDir: File, prefix: String = "screen"): File {
        outDir.mkdirs()
        val root: View = activity.window.decorView.rootView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val file = File(outDir, "${prefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bmp.recycle()
        return file
    }

    fun shareWithClient(context: Context, attachment: File, subject: String, body: String, to: String = "") {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", attachment)
        val mime = if (attachment.extension.equals("png", true)) "image/png" else "text/csv"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Send email"))
    }

    suspend fun sendViaSmtp(cfg: SmtpConfig, attachment: File, subject: String, body: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(cfg.host.isNotBlank() && cfg.toAddress.isNotBlank()) { "Missing SMTP host or recipient" }
                val props = Properties().apply {
                    put("mail.smtp.host", cfg.host)
                    put("mail.smtp.port", cfg.port.toString())
                    put("mail.smtp.auth", cfg.username.isNotBlank().toString())
                    if (cfg.useStartTls) put("mail.smtp.starttls.enable", "true")
                    else put("mail.smtp.ssl.enable", "true")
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