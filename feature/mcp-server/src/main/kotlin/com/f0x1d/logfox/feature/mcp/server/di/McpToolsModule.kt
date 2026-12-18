package com.f0x1d.logfox.feature.mcp.server.di

import com.f0x1d.logfox.feature.mcp.server.LogFoxMcpTools
import com.f0x1d.logfox.feature.mcp.server.LogFoxMcpToolsDependencies
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object McpToolsModule {

    @Provides
    @Singleton
    fun provideTools(dependencies: LogFoxMcpToolsDependencies): LogFoxMcpTools =
        LogFoxMcpTools(dependencies)
}
