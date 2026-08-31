/*
 * Copyright (C) 2026
 *
 * This file is part of QUIK.
 *
 * QUIK is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package dev.octoshrimpy.quik.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.octoshrimpy.quik.util.Preferences
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class ForwardSmsWorker(appContext: Context, workerParams: WorkerParameters) :
    Worker(appContext, workerParams) {

    lateinit var prefs: Preferences

    override fun doWork(): Result {
        if (!prefs.webhookEnabled.get()) return Result.success()

        val webhookUrl = prefs.webhookUrl.get().trim()
        if (webhookUrl.isBlank()) return Result.failure()

        val eventId = inputData.getString(INPUT_EVENT_ID) ?: return Result.failure()
        val sender = inputData.getString(INPUT_SENDER) ?: return Result.failure()
        val body = inputData.getString(INPUT_BODY) ?: return Result.failure()
        val receivedAt = inputData.getLong(INPUT_RECEIVED_AT, 0L)
        val subscriptionId = inputData.getInt(INPUT_SUBSCRIPTION_ID, -1)

        val deviceId = prefs.webhookDeviceId.get().trim()
        val payload = JSONObject().apply {
            put("eventId", eventId)
            put("sender", sender)
            put("body", body)
            put("receivedAt", receivedAt)
            put("subscriptionId", subscriptionId.takeIf { it >= 0 } ?: JSONObject.NULL)
            put("deviceId", deviceId.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        }

        val request = Request.Builder()
            .url(webhookUrl)
            .header("Idempotency-Key", eventId)
            .header("User-Agent", "QUIK-SMS-Webhook/1.0")
            .apply {
                val username = prefs.webhookUsername.get()
                val password = prefs.webhookPassword.get()
                if (username.isNotBlank() || password.isNotBlank()) {
                    header("Authorization", Credentials.basic(username, password))
                }
            }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            HTTP_CLIENT.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> Result.success()
                    response.code == 408 || response.code == 429 || response.code >= 500 -> Result.retry()
                    else -> {
                        Timber.e("Webhook rejected SMS event %s with HTTP %d", eventId, response.code)
                        Result.failure(workDataOf(OUTPUT_HTTP_STATUS to response.code))
                    }
                }
            }
        } catch (error: IOException) {
            Timber.w(error, "Webhook delivery failed for SMS event %s", eventId)
            Result.retry()
        } catch (error: IllegalArgumentException) {
            Timber.e(error, "Invalid webhook configuration")
            Result.failure()
        }
    }

    companion object {
        const val INPUT_EVENT_ID = "eventId"
        const val INPUT_SENDER = "sender"
        const val INPUT_BODY = "body"
        const val INPUT_RECEIVED_AT = "receivedAt"
        const val INPUT_SUBSCRIPTION_ID = "subscriptionId"
        const val OUTPUT_HTTP_STATUS = "httpStatus"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HTTP_CLIENT = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        fun enqueue(
            context: Context,
            eventId: String,
            sender: String,
            body: String,
            receivedAt: Long,
            subscriptionId: Int,
        ): UUID {
            val request = OneTimeWorkRequestBuilder<ForwardSmsWorker>()
                .setInputData(workDataOf(
                    INPUT_EVENT_ID to eventId,
                    INPUT_SENDER to sender,
                    INPUT_BODY to body,
                    INPUT_RECEIVED_AT to receivedAt,
                    INPUT_SUBSCRIPTION_ID to subscriptionId,
                ))
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "sms-webhook-$eventId",
                ExistingWorkPolicy.KEEP,
                request,
            )
            return request.id
        }
    }
}
