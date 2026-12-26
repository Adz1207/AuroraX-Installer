// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package com.rosan.installer.di

import com.rosan.installer.core.reflection.ReflectionProvider
import com.rosan.installer.core.reflection.ReflectionProviderImpl
import com.rosan.installer.data.autoclicker.AutoClickerScriptRepositoryImpl
import com.rosan.installer.domain.aurora.AuroraAccessVerifier
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerScriptRepository
import com.rosan.installer.framework.aurora.AuroraAccessVerifierImpl
import com.rosan.installer.framework.autoclicker.AutoClickerControllerImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

val coreModule = module {
    // Provide a global coroutine scope for application-level background tasks
    single<CoroutineScope>(named("AppScope")) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    singleOf(::ReflectionProviderImpl) { bind<ReflectionProvider>() }

    single<AuroraAccessVerifier> {
        AuroraAccessVerifierImpl(
            context = androidContext(),
            licenseRepository = get(),
            appScope = get(named("AppScope")),
            defaultPresetManager = get(),
        )
    }

    single<AutoClickerScriptRepository> {
        AutoClickerScriptRepositoryImpl(
            context = androidContext(),
            json = get(),
        )
    }

    single<AutoClickerController> {
        AutoClickerControllerImpl(
            context = androidContext(),
            appScope = get(named("AppScope")),
            scriptRepository = get(),
            systemAppProvider = get(),
        )
    }
}
