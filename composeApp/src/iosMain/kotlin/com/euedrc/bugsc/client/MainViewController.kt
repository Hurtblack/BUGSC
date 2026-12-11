package com.euedrc.bugsc.client

import androidx.compose.ui.window.ComposeUIViewController

fun MainViewController() = MainViewController(iosDistributionServices)

fun MainViewController(services: ClientOnlineServices) = ComposeUIViewController { SCMobiGlasApp(services) }
