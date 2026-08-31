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
package dev.octoshrimpy.quik.feature.settings

import android.os.Bundle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.android.AndroidInjection
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.base.QkThemedActivity
import dev.octoshrimpy.quik.databinding.WebhookSettingsActivityBinding
import dev.octoshrimpy.quik.worker.ForwardSmsWorker
import java.net.URL
import java.util.UUID

class WebhookSettingsActivity : QkThemedActivity() {

    private lateinit var binding: WebhookSettingsActivityBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)

        binding = WebhookSettingsActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setTitle(R.string.settings_webhook_title)
        showBackButton(true)

        binding.webhookEnabled.isChecked = prefs.webhookEnabled.get()
        binding.webhookUrl.setText(prefs.webhookUrl.get())
        binding.webhookUsername.setText(prefs.webhookUsername.get())
        binding.webhookPassword.setText(prefs.webhookPassword.get())
        binding.webhookDeviceId.setText(prefs.webhookDeviceId.get())

        binding.saveWebhook.setOnClickListener {
            if (saveSettings()) showStatus(getString(R.string.settings_webhook_saved), false)
        }
        binding.testWebhook.setOnClickListener {
            if (!saveSettings()) return@setOnClickListener
            if (!prefs.webhookEnabled.get()) {
                showStatus(getString(R.string.settings_webhook_enable_first), true)
                return@setOnClickListener
            }

            val requestId = ForwardSmsWorker.enqueue(
                context = this,
                eventId = UUID.randomUUID().toString(),
                sender = "QUIK-TEST",
                body = "QUIK Webhook test verification code is 246810",
                receivedAt = System.currentTimeMillis(),
                subscriptionId = -1,
            )
            showStatus(getString(R.string.settings_webhook_test_queued), false)

            WorkManager.getInstance(this).getWorkInfoByIdLiveData(requestId)
                .observe(this) { info ->
                    when (info?.state) {
                        WorkInfo.State.RUNNING -> showStatus(getString(R.string.settings_webhook_test_running), false)
                        WorkInfo.State.SUCCEEDED -> showStatus(getString(R.string.settings_webhook_test_success), false)
                        WorkInfo.State.FAILED -> showStatus(
                            getString(
                                R.string.settings_webhook_test_failed,
                                info.outputData.getInt(ForwardSmsWorker.OUTPUT_HTTP_STATUS, 0),
                            ),
                            true,
                        )
                        else -> Unit
                    }
                }
        }
    }

    private fun saveSettings(): Boolean {
        val url = binding.webhookUrl.text.toString().trim()
        val parsedUrl = runCatching { URL(url) }.getOrNull()
        if (parsedUrl == null || parsedUrl.protocol !in setOf("http", "https")) {
            showStatus(getString(R.string.settings_webhook_invalid_url), true)
            return false
        }

        prefs.webhookEnabled.set(binding.webhookEnabled.isChecked)
        prefs.webhookUrl.set(url)
        prefs.webhookUsername.set(binding.webhookUsername.text.toString())
        prefs.webhookPassword.set(binding.webhookPassword.text.toString())
        prefs.webhookDeviceId.set(binding.webhookDeviceId.text.toString().trim())
        return true
    }

    private fun showStatus(message: String, error: Boolean) {
        binding.webhookStatus.text = message
        binding.webhookStatus.setTextColor(getColor(if (error) android.R.color.holo_red_dark else android.R.color.holo_green_dark))
    }
}
