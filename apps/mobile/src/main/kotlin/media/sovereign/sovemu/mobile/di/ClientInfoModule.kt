package media.sovereign.sovemu.mobile.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import media.sovereign.sovemu.core.ClientInfo
import media.sovereign.sovemu.core.ClientKind
import media.sovereign.sovemu.mobile.BuildConfig

/**
 * Which app this is: the only thing that knows which surface this build is. A phone or a tablet
 * by the screen's smallest width when the app starts.
 */
@Module
@InstallIn(SingletonComponent::class)
object ClientInfoModule {
    @Provides
    @Singleton
    fun provideClientInfo(@ApplicationContext context: Context): ClientInfo = ClientInfo(
        ClientKind.handheld(context.resources.configuration.smallestScreenWidthDp),
        BuildConfig.VERSION_NAME,
        BuildConfig.GIT_SHA,
    )
}
