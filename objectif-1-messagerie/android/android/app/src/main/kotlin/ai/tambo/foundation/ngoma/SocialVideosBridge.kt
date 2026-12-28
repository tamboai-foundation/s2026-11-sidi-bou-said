package ai.tambo.foundation.ngoma

import android.content.Context
import android.os.Handler
import android.os.Looper
import ai.tambo.foundation.ngoma.models.Commentaire
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Publication
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.db.Tdb
import ai.tambo.tmodeler.field.operation.eq
import ai.tambo.tmodeler.modeler.TModeler
import ai.tambo.tmodeler.ms.ext.filter
import ai.tambo.tmodeler.ms.ext.lazy
import ai.tambo.tmodeler.thread.TGate
import ai.tambo.tmodeler.util.Tcontext
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

object SocialVideosBridge {
    private const val DB_VERSION = 1
    private var initialized = false
    private var eventSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun register(context: Context, messenger: BinaryMessenger) {
        if (!initialized) {
            TModeler.start().connect(
                Tdb.Builder()
                    .type(Tdb.Type.SQLITE)
                    .context(Tcontext(context.applicationContext))
                    .dbDir("db/")
                    .dbName("ngoma-main-$DB_VERSION")
                    .accept(Publication().clazz().getPackage())
                    .start()!!
            )
            initialized = true
            seedInitialFeed()
        }

        EventChannel(messenger, "com.ngoma/social_videos/events")
            .setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(args: Any?, events: EventChannel.EventSink?) {
                    eventSink = events
                }
                override fun onCancel(args: Any?) {
                    eventSink = null
                }
            })

        MethodChannel(messenger, "com.ngoma/social_videos")
            .setMethodCallHandler { call, result ->
                try {
                    val currentUserId = (call.argument<Number>("currentUserId") ?: 1L).toLong()

                    // Délégation des commentaires & réponses à CommentaireHandler
                    if (CommentaireHandler.handle(call, result, currentUserId) { postId ->
                            notifyChanged("comments:$postId")
                        }) return@setMethodCallHandler

                    when (call.method) {
                        // ─── LECTURE DU FIL ET DES PUBLICATIONS ──────────────────────
                        "getFeed" -> {
                            val authorFilter = call.argument<Number>("userId")?.toLong()
                            val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                                val allLikes = Like.tms.all()git
                                val pubs = if (authorFilter != null) {
                                    val author = User.tms.get(authorFilter)
                                    if (author == null) emptyList()
                                    else {
                                        val p = Publication.tms.lambda
                                        Publication.tms.with(p).lazy().filter(p.author eq author).build()
                                    }
                                } else {
                                    Publication.tms.all()
                                }
                                pubs.sortedByDescending { it.createdAt_ }
                                    .map { postToMap(it, allLikes) }
                            }
                            result.success(list)
                        }

                        // ─── CRÉATION D'UNE PUBLICATION ─────────────────────────────
                        "publishPost" -> {
                            val caption = call.argument<String>("caption")?.trim() ?: ""
                            val mediaPath = call.argument<String>("mediaPath")?.trim() ?: ""
                            if (caption.isEmpty() && mediaPath.isEmpty()) {
                                return@setMethodCallHandler result.error("VALIDATION_FAILED", "Légende ou média requis", null)
                            }
                            val created = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                                val author = ensureUser(currentUserId)
                                val pub = Publication().apply {
                                    author_ = author
                                    caption_ = caption
                                    mediaType_ = mediaPath
                                    createdAt_ = System.currentTimeMillis()
                                    edited_ = false
                                }.also { it.save() }
                                postToMap(pub, emptyList())
                            }
                            notifyChanged("posts")
                            result.success(created)
                        }

                        // ─── MODIFICATION D'UNE PUBLICATION (RÈGLE : AUTEUR UNIQUEMENT) ─
                        "editPost" -> {
                            val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                            val caption = call.argument<String>("caption")?.trim() ?: ""
                            TGate.data {
                                val pub = Publication.tms.get(postId)
                                    ?: throw IllegalArgumentException("Publication introuvable")
                                if (!pub.author.available() || pub.author_._id != currentUserId) {
                                    throw SecurityException("Seul l'auteur peut modifier sa publication")
                                }
                                pub.caption_ = caption
                                pub.edited_ = true
                                pub.update()
                            }
                            notifyChanged("posts")
                            result.success(null)
                        }

                        // ─── SUPPRESSION D'UNE PUBLICATION (RÈGLE : AUTEUR UNIQUEMENT) ──
                        "removePost" -> {
                            val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                            TGate.data {
                                val pub = Publication.tms.get(postId) ?: return@data
                                if (!pub.author.available() || pub.author_._id != currentUserId) {
                                    throw SecurityException("Seul l'auteur peut supprimer sa publication")
                                }
                                // Nettoyage des commentaires et likes liés
                                Commentaire.tms.all()
                                    .filter { it.publication.available() && it.publication_._id == postId }
                                    .forEach { it.delete() }
                                Like.tms.all()
                                    .filter { it.publication.available() && it.publication_._id == postId }
                                    .forEach { it.delete() }
                                pub.delete()
                            }
                            notifyChanged("posts")
                            result.success(null)
                        }

                        // ─── LIKE / UNLIKE PUBLICATION ──────────────────────────────
                        "toggleLike" -> {
                            val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                            TGate.data {
                                val pub = Publication.tms.get(postId) ?: return@data
                                val user = ensureUser(currentUserId)
                                val existing = Like.tms.all().firstOrNull {
                                    it.user.available() && it.user_._id == user._id &&
                                            it.publication.available() && it.publication_._id == postId
                                }
                                if (existing != null) {
                                    existing.delete()
                                } else {
                                    Like().apply {
                                        user_ = user
                                        publication_ = pub
                                        createdAt_ = System.currentTimeMillis()
                                    }.save()
                                }
                            }
                            notifyChanged("posts")
                            result.success(null)
                        }

                        // ─── LECTURE DES COMMENTAIRES D'UNE PUBLICATION ─────────────
                        "getComments" -> {
                            val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                            val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                                val pub = Publication.tms.get(postId) ?: return@dataResult emptyList()
                                val allLikes = Like.tms.all()
                                val c = Commentaire.tms.lambda
                                Commentaire.tms.with(c).lazy().filter(c.publication eq pub).build()
                                    .sortedBy { it.createdAt_ }
                                    .map { commentToMap(it, allLikes) }
                            }
                            result.success(list)
                        }

                        // ─── AJOUT COMMENTAIRE OU RÉPONSE (1 NIVEAU) ────────────────
                        "addComment" -> {
                            val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                            val text = call.argument<String>("text")?.trim() ?: ""
                            val parentId = call.argument<Number>("parentId")?.toLong()
                            if (text.isEmpty()) return@setMethodCallHandler result.success(null)

                            TGate.data {
                                val pub = Publication.tms.get(postId) ?: return@data
                                val user = ensureUser(currentUserId)
                                val parentObj = parentId?.let { Commentaire.tms.get(it) }
                                Commentaire().apply {
                                    publication_ = pub
                                    author_ = user
                                    if (parentObj != null) parent_ = parentObj
                                    content_ = text
                                    createdAt_ = System.currentTimeMillis()
                                    edited_ = false
                                    deleted_ = false
                                }.save()
                            }
                            notifyChanged("comments:$postId")
                            result.success(null)
                        }

                        // ─── MODIFICATION COMMENTAIRE (RÈGLE : AUTEUR UNIQUEMENT) ───
                        "editComment" -> {
                            val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                            val text = call.argument<String>("text")?.trim() ?: ""
                            var postId = 0L
                            TGate.data {
                                val comment = Commentaire.tms.get(commentId) ?: return@data
                                if (!comment.author.available() || comment.author_._id != currentUserId) {
                                    throw SecurityException("Seul l'auteur peut modifier son commentaire")
                                }
                                if (comment.deleted_) {
                                    throw IllegalStateException("Impossible de modifier un commentaire supprimé")
                                }
                                postId = if (comment.publication.available()) comment.publication_._id else 0L
                                comment.content_ = text
                                comment.edited_ = true
                                comment.update()
                            }
                            notifyChanged("comments:$postId")
                            result.success(null)
                        }

                        // ─── SUPPRESSION COMMENTAIRE (RÈGLE : AUTEUR UNIQUEMENT) ────
                        "removeComment" -> {
                            val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                            var postId = 0L
                            TGate.data {
                                val comment = Commentaire.tms.get(commentId) ?: return@data
                                if (!comment.author.available() || comment.author_._id != currentUserId) {
                                    throw SecurityException("Seul l'auteur peut supprimer son commentaire")
                                }
                                postId = if (comment.publication.available()) comment.publication_._id else 0L
                                // Suppression logique pour conserver l'arbre des réponses
                                comment.content_ = ""
                                comment.deleted_ = true
                                comment.update()
                            }
                            notifyChanged("comments:$postId")
                            result.success(null)
                        }

                        // ─── LIKE / UNLIKE COMMENTAIRE ──────────────────────────────
                        "toggleCommentLike" -> {
                            val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                            var postId = 0L
                            TGate.data {
                                val comment = Commentaire.tms.get(commentId) ?: return@data
                                val user = ensureUser(currentUserId)
                                postId = if (comment.publication.available()) comment.publication_._id else 0L
                                val existing = Like.tms.all().firstOrNull {
                                    it.user.available() && it.user_._id == user._id &&
                                            it.commentaire.available() && it.commentaire_._id == commentId
                                }
                                if (existing != null) {
                                    existing.delete()
                                } else {
                                    Like().apply {
                                        user_ = user
                                        commentaire_ = comment
                                        createdAt_ = System.currentTimeMillis()
                                    }.save()
                                }
                            }
                            notifyChanged("comments:$postId")
                            result.success(null)
                        }

                        else -> result.notImplemented()
                    }
                } catch (e: SecurityException) {
                    result.error("FORBIDDEN", e.message, null)
                } catch (e: Exception) {
                    result.error("SERVER_ERROR", e.message, null)
                }
            }
    }

    private fun notifyChanged(topic: String) {
        mainHandler.post { eventSink?.success(topic) }
    }

    /** Garantit que l'utilisateur existe dans TModeler même si le module User est encore en mock. */
    private fun ensureUser(userId: Long): User {
        return User.tms.get(userId) ?: User().apply {
            fullName_ = "Utilisateur #$userId"
            joinedAt_ = System.currentTimeMillis()
        }.also { it.save() }
    }

    private fun seedInitialFeed() {
        TGate.data {
            if (Publication.tms.size() == 0L) {
                val now = System.currentTimeMillis()
                val u1 = ensureUser(101L).apply { if (fullName_.startsWith("Utilisateur")) { fullName_ = "Aïcha Nguema"; update() } }
                val u2 = ensureUser(102L).apply { if (fullName_.startsWith("Utilisateur")) { fullName_ = "Moussa Diallo"; update() } }

                val p1 = Publication().apply {
                    author_ = u1
                    caption_ = "Ma première application de messagerie, étape par étape ✨"
                    createdAt_ = now - 3600_000L
                }.also { it.save() }

                Publication().apply {
                    author_ = u2
                    caption_ = "Un petit tour dans les coulisses de notre équipe 🎬"
                    createdAt_ = now - 7200_000L
                }.also { it.save() }

                val c1 = Commentaire().apply {
                    publication_ = p1
                    author_ = u2
                    content_ = "Bravo, très clair !"
                    createdAt_ = now - 3000_000L
                }.also { it.save() }

                Commentaire().apply {
                    publication_ = p1
                    author_ = u1
                    parent_ = c1
                    content_ = "Merci Moussa !"
                    createdAt_ = now - 2500_000L
                }.also { it.save() }
            }
        }
    }

    private fun postToMap(p: Publication, allLikes: List<Like>): Map<String, Any?> {
        val likes = allLikes
            .filter { it.publication.available() && it.publication_._id == p._id && it.user.available() }
            .map { it.user_._id.toInt() }
        return mapOf(
            "id" to p._id.toInt(),
            "authorId" to if (p.author.available()) p.author_._id.toInt() else 0,
            "caption" to p.caption_,
            "mediaPath" to p.mediaType_,
            "time" to p.createdAt_,
            "edited" to p.edited_,
            "likes" to likes
        )
    }

    private fun commentToMap(c: Commentaire, allLikes: List<Like>): Map<String, Any?> {
        val likes = allLikes
            .filter { it.commentaire.available() && it.commentaire_._id == c._id && it.user.available() }
            .map { it.user_._id.toInt() }
        return mapOf(
            "id" to c._id.toInt(),
            "postId" to if (c.publication.available()) c.publication_._id.toInt() else 0,
            "authorId" to if (c.author.available()) c.author_._id.toInt() else 0,
            "text" to c.content_,
            "time" to c.createdAt_,
            "parentId" to if (c.parent.available()) c.parent_._id.toInt() else null,
            "edited" to c.edited_,
            "deleted" to c.deleted_,
            "likes" to likes
        )
    }
}
