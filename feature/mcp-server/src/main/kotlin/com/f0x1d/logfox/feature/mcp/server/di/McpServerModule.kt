package com.f0x1d.logfox.feature.mcp.server.di

import com.f0x1d.logfox.feature.mcp.server.McpConfigProvider
import com.f0x1d.logfox.feature.mcp.server.McpConfigProviderImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class McpServerModule {

    @Binds
    @Singleton
    abstract fun bindMcpConfigProvider(
        impl: McpConfigProviderImpl,
    ): McpConfigProvider
}
