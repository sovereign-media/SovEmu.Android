package media.sovereign.sovemu.firetv.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import media.sovereign.sovemu.core.ClientInfo
import media.sovereign.sovemu.core.ClientKind
import media.sovereign.sovemu.firetv.BuildConfig

/** Which app this is: the only thing that knows which surface this build is. */
@Module
@InstallIn(SingletonComponent::class)
object ClientInfoModule {
    @Provides
    @Singleton
    fun provideClientInfo(): ClientInfo =
        ClientInfo(ClientKind.TV, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA)
}
