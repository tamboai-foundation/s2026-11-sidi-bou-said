package ai.tambo.foundation.ngoma

import ai.tambo.foundation.ngoma.models.Note
import ai.tambo.tmodeler.db.Tcontext
import ai.tambo.tmodeler.db.Tdb
import ai.tambo.tmodeler.modeler.TModeler
import android.app.Application

import ai.tambo.foundation.ngoma.models.Commentaire
import ai.tambo.foundation.ngoma.models.Conversation
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Message
import ai.tambo.foundation.ngoma.models.MessageReaction
import ai.tambo.foundation.ngoma.models.Publication
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.foundation.ngoma.models.Session

/**
 * TModeler initialisation (Maven Central: co.tamboai:TModeler).
 * Local SQLite only: the UI currently talks to mocks (see README.md).
 */

object NGomaTm {
    /** Increment to restart every device from an empty database. */
    const val DB_VERSION = 3

    private var started = false

    @Synchronized
    fun start(app: Application) {
        if (started) return
        started = true

        TModeler
            .start()
            .connect(
                Tdb.Builder()
                    .type(Tdb.Type.SQLITE)
                    .context(Tcontext(app))
                    .dbDir("db/")
                    .dbName("ngoma-$DB_VERSION")
                    .accept(Note().clazz().getPackage())
                    .start()!!
            )

        Note.tms.commit()
        User.tms.commit()
        Conversation.tms.commit()
        Message.tms.commit()
        MessageReaction.tms.commit()
        Publication.tms.commit()
        Commentaire.tms.commit()
        Like.tms.commit()
        Session.tms.commit()
    }
}