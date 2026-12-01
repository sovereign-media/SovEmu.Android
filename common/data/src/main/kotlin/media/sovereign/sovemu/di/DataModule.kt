package media.sovereign.sovemu.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import media.sovereign.sovemu.ClientEvents
import media.sovereign.sovemu.Sessions
import media.sovereign.sovemu.Settings
import media.sovereign.sovemu.SovEmuApi
import media.sovereign.sovemu.Store
import media.sovereign.sovemu.core.ClientInfo

/** The scope of work that lives as long as the app's process, not a screen's or an activity's. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/**
 * The server, the accounts and the library's state, one of each for the whole process: the
 * session ([SovEmuApi.session]) is the one owner of every token, whatever activity, service or
 * job asks for one.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Provides
    @Singleton
    fun provideApi(
        settings: Settings,
        clientInfo: ClientInfo,
        @ApplicationContext context: Context,
    ): SovEmuApi = SovEmuApi(settings, clientInfo.kind, ClientEvents.deviceName(context))

    /** Game sessions, owned by the app: a stop asked for as the player leaves always finishes. */
    @Provides
    @Singleton
    fun provideSessions(api: SovEmuApi, @ApplicationScope scope: CoroutineScope): Sessions =
        Sessions(api, scope)

    @Provides
    @Singleton
    fun provideStore(api: SovEmuApi, @ApplicationScope scope: CoroutineScope): Store =
        Store(api, scope)
}
