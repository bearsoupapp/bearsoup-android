package app.bearsoup.example

import android.app.Application
import app.bearsoup.sdk.Bearsoup
import app.bearsoup.sdk.BearsoupUser

/** The same code as the README, so it really compiles. */
class ExampleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Bearsoup.configure(
            this,
            project = BuildConfig.BEARSOUP_PROJECT,
            host = BuildConfig.BEARSOUP_HOST.ifEmpty { null },
        )
        Bearsoup.identify(BearsoupUser(id = "example-android-1", name = "Bia", email = "bia@example.com"))
    }
}
