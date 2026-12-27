package com.odkan.android.agent.runtime.tools

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SendSmsTool : AgentTool {
    override val name = "send_sms"
    override val description = "Sends an SMS text message to a phone number directly (or opens SMS composer if direct permission is unavailable)."
    override val parametersSchema = schema(
        properties = mapOf(
            "phone_number" to prop("STRING", "Recipient phone number."),
            "message" to prop("STRING", "SMS message body.")
        ),
        required = listOf("phone_number", "message")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val phone = args.optString("phone_number", "").trim()
        val message = args.optString("message", "")
        if (phone.isBlank() || message.isBlank()) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Both phone_number and message are required.")
                }
            )
        }

        val hasSendSms = ContextCompat.checkSelfPermission(
            ctx.appContext,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (hasSendSms) {
            return try {
                @Suppress("DEPRECATION")
                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ctx.appContext.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
                } else {
                    SmsManager.getDefault()
                }
                val parts = smsManager.divideMessage(message)
                if (parts.size > 1) {
                    smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(phone, null, message, null, null)
                }
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", true)
                        put("phone_number", phone)
                        put("method", "direct_sms")
                    },
                    statusMessage = "SMS gönderildi: $phone",
                    voiceMessage = "SMS gönderildi"
                )
            } catch (e: Exception) {
                ToolExecutionOutcome.Continue(
                    responsePayload = JSONObject().apply {
                        put("success", false)
                        put("error", e.localizedMessage ?: "Failed to send SMS")
                    }
                )
            }
        }

        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.appContext.startActivity(intent)
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("phone_number", phone)
                    put("method", "composer_intent")
                    put("note", "SEND_SMS permission was not granted; opened SMS composer with pre-filled message.")
                },
                statusMessage = "SMS ekranı açıldı: $phone",
                voiceMessage = "SMS uygulaması açıldı"
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Failed to open SMS app")
                }
            )
        }
    }
}

object ReadSmsTool : AgentTool {
    override val name = "read_sms"
    override val description = "Reads recent SMS messages from the device inbox/sent box."
    override val parametersSchema = schema(
        properties = mapOf(
            "limit" to prop("INTEGER", "Maximum number of SMS messages to return (default 10, max 30)."),
            "filter" to prop("STRING", "Optional sender number or message text substring filter.")
        )
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val hasReadSms = ContextCompat.checkSelfPermission(
            ctx.appContext,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasReadSms) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "READ_SMS permission is not granted.")
                }
            )
        }

        val limit = args.optInt("limit", 10).coerceIn(1, 30)
        val filter = args.optString("filter", "").trim().lowercase()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val messages = JSONArray()

        return try {
            val projection = arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE
            )
            ctx.appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)

                while (cursor.moveToNext() && messages.length() < limit) {
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx) ?: "" else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx) ?: "" else ""
                    val dateMs = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX

                    if (filter.isNotEmpty()) {
                        val hay = "$address $body".lowercase()
                        if (!hay.contains(filter)) continue
                    }

                    messages.put(JSONObject().apply {
                        put("address", address)
                        put("body", body)
                        put("date", sdf.format(Date(dateMs)))
                        put("direction", if (type == Telephony.Sms.MESSAGE_TYPE_SENT) "sent" else "inbox")
                    })
                }
            }

            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("count", messages.length())
                    put("messages", messages)
                },
                statusMessage = "${messages.length()} SMS okundu"
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Failed to read SMS")
                }
            )
        }
    }
}
