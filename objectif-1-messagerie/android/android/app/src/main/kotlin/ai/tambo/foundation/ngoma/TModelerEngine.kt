package ai.tambo.foundation.ngoma

import android.content.Context
import android.os.Handler
import android.os.Looper
import ai.tambo.foundation.ngoma.models.*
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

object TModelerEngine {
    private const val DB_VERSION = 1
    private var initialized = false
    private var currentUserId: Long? = null

    private var accountEventSink: EventChannel.EventSink? = null
    private var messagingEventSink: EventChannel.EventSink? = null
    private var socialEventSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun init(context: Context, messenger: BinaryMessenger) {
        if (!initialized) {
            TModeler.start().connect(
                Tdb.Builder()
                    .type(Tdb.Type.SQLITE)
                    .context(Tcontext(context.applicationContext))
                    .dbDir("db/")
                    .dbName("ngoma-main-$DB_VERSION")
                    .accept(User().clazz().getPackage())
                    .start()!!
            )
            initialized = true
            seedIfEmpty(context)
        }

        // Restauration de l'utilisateur courant depuis SharedPreferences
        val prefs = context.getSharedPreferences("ngoma_tmodeler_session", Context.MODE_PRIVATE)
        val savedId = prefs.getLong("current_user_id", -1L)
        if (savedId > 0) currentUserId = savedId

        registerChannels(context, messenger)
    }

    private fun emitAccount(event: String) = mainHandler.post { accountEventSink?.success(event) }
    private fun emitMessaging(event: String) = mainHandler.post { messagingEventSink?.success(event) }
    private fun emitSocial(event: String) = mainHandler.post { socialEventSink?.success(event) }

    private fun iso(ms: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }

    private fun seedIfEmpty(context: Context) {
        TGate.data {
            if (User.tms.size() == 0L) {
                val now = System.currentTimeMillis()
                val u1 = User().apply {
                    fullName_ = "Aïcha Nguema"
                    email_ = "aicha@ngoma.app"
                    phone_ = "+237690000101"
                    password_ = "123456"
                    bio_ = "Développeuse mobile, Douala."
                    joinedAt_ = now - 30L * 86400_000
                }.also { it.save() }

                val u2 = User().apply {
                    fullName_ = "Moussa Diallo"
                    email_ = "moussa@ngoma.app"
                    phone_ = "+237690000102"
                    password_ = "123456"
                    bio_ = "Cybersécurité, Yaoundé."
                    joinedAt_ = now - 20L * 86400_000
                }.also { it.save() }

                val u3 = User().apply {
                    fullName_ = "Grace Mballa"
                    email_ = "grace@ngoma.app"
                    phone_ = "+237690000103"
                    password_ = "123456"
                    bio_ = "Design et vidéo, Douala."
                    joinedAt_ = now - 12L * 86400_000
                }.also { it.save() }

                // Publications initiales (Module 3)
                val p1 = Publication().apply {
                    author_ = u1
                    caption_ = "Ma première application de messagerie avec TModeler ✨"
                    createdAt_ = now - 3600_000L
                }.also { it.save() }

                Publication().apply {
                    author_ = u2
                    caption_ = "Pourquoi on chiffre les messages ? Explication rapide 🔒"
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
                    createdAt_ = now - 2400_000L
                }.also { it.save() }
            }
        }
    }

    private fun registerChannels(context: Context, messenger: BinaryMessenger) {
        val prefs = context.getSharedPreferences("ngoma_tmodeler_session", Context.MODE_PRIVATE)

        // ─── 1. MODULE COMPTE & UTILISATEURS (com.ngoma/account) ─────────────
        EventChannel(messenger, "com.ngoma/account/events").setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(args: Any?, events: EventChannel.EventSink?) { accountEventSink = events }
            override fun onCancel(args: Any?) { accountEventSink = null }
        })

        MethodChannel(messenger, "com.ngoma/account").setMethodCallHandler { call, result ->
            try {
                when (call.method) {
                    "restoreSession", "getSessionSnapshot" -> result.success(buildSessionSnapshot())
                    "login" -> {
                        val id = call.argument<String>("identifier")?.trim() ?: ""
                        val pwd = call.argument<String>("password") ?: ""
                        val session = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val u = User.tms.all().firstOrNull {
                                it.email_.equals(id, true) || it.phone_ == id || it.fullName_.equals(id, true)
                            } ?: User().apply {
                                fullName_ = if (id.contains("@")) id.substringBefore("@") else id
                                email_ = if (id.contains("@")) id else ""
                                phone_ = if (id.contains("@")) "" else id
                                password_ = pwd
                                joinedAt_ = System.currentTimeMillis()
                            }.also { it.save() }

                            if (u.password_.isNotEmpty() && pwd.isNotEmpty() && u.password_ != pwd) {
                                throw SecurityException("Mot de passe incorrect")
                            }
                            currentUserId = u._id
                            prefs.edit().putLong("current_user_id", u._id).apply()
                            buildSessionSnapshot()
                        }
                        emitAccount("session")
                        result.success(session)
                    }
                    "requestOtp" -> result.success(null)
                    "register" -> {
                        val fullName = call.argument<String>("fullName")?.trim() ?: "Utilisateur"
                        val email = call.argument<String>("email")?.trim() ?: ""
                        val phone = call.argument<String>("phone")?.trim() ?: ""
                        val password = call.argument<String>("password") ?: ""
                        val session = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val u = User().apply {
                                fullName_ = fullName
                                email_ = email
                                phone_ = phone
                                password_ = password
                                joinedAt_ = System.currentTimeMillis()
                            }.also { it.save() }
                            currentUserId = u._id
                            prefs.edit().putLong("current_user_id", u._id).apply()
                            buildSessionSnapshot()
                        }
                        emitAccount("session")
                        result.success(session)
                    }
                    "logout" -> {
                        currentUserId = null
                        prefs.edit().remove("current_user_id").apply()
                        emitAccount("session")
                        result.success(buildSessionSnapshot())
                    }
                    "updateProfile" -> {
                        val fields = call.argument<Map<String, Any?>>("fields") ?: emptyMap()
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Non connecté", null)
                        val session = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val u = User.tms.get(uid) ?: throw IllegalStateException("Introuvable")
                            val fn = fields["firstName"] as? String
                            val ln = fields["lastName"] as? String
                            if (fn != null || ln != null) {
                                u.fullName_ = listOfNotNull(fn, ln).joinToString(" ").trim()
                            }
                            (fields["email"] as? String)?.let { u.email_ = it }
                            (fields["phone"] as? String)?.let { u.phone_ = it }
                            u.update()
                            buildSessionSnapshot()
                        }
                        emitAccount("session")
                        emitSocial("users")
                        result.success(session)
                    }
                    "getProfessionalSpaces" -> result.success(emptyList<Any>())
                    "setupStatus" -> result.success(mapOf("status" to "ready", "progress" to 1.0))
                    else -> result.success(buildSessionSnapshot())
                }
            } catch (e: SecurityException) {
                result.error("FORBIDDEN", e.message, null)
            } catch (e: Exception) {
                result.error("SERVER_ERROR", e.message, null)
            }
        }

        // ─── 2. MODULE UTILISATEURS & VIDÉOS (com.ngoma/social) ──────────────
        EventChannel(messenger, "com.ngoma/social/events").setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(args: Any?, events: EventChannel.EventSink?) { socialEventSink = events }
            override fun onCancel(args: Any?) { socialEventSink = null }
        })

        MethodChannel(messenger, "com.ngoma/social").setMethodCallHandler { call, result ->
            try {
                when (call.method) {
                    "getUsers" -> {
                        val query = (call.argument<String>("query") ?: "").trim().lowercase()
                        val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            val meId = currentUserId
                            User.tms.all()
                                .filter { it.isActive_ }
                                .filter { query.isEmpty() || it.fullName_.lowercase().contains(query) || it.bio_.lowercase().contains(query) }
                                .sortedByDescending { it._id == meId }
                                .map { userToMap(it) }
                        }
                        result.success(list)
                    }
                    "updateMySocialProfile" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Non connecté", null)
                        val name = call.argument<String>("name")
                        val bio = call.argument<String>("bio")
                        TGate.data {
                            val u = User.tms.get(uid) ?: return@data
                            if (!name.isNullOrBlank()) u.fullName_ = name.trim()
                            if (bio != null) u.bio_ = bio.trim()
                            u.update()
                        }
                        emitSocial("users")
                        emitAccount("session")
                        result.success(null)
                    }
                    "deleteAccount" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Non connecté", null)
                        TGate.data {
                            val u = User.tms.get(uid) ?: return@data
                            // Règle métier : l'utilisateur ne peut supprimer que son propre compte
                            u.delete()
                        }
                        currentUserId = null
                        prefs.edit().remove("current_user_id").apply()
                        emitSocial("users")
                        emitAccount("session")
                        result.success(null)
                    }
                    "getFeed" -> {
                        val userIdFilter = call.argument<Number>("userId")?.toLong()
                        val posts = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            val allLikes = Like.tms.all()
                            Publication.tms.all()
                                .filter { userIdFilter == null || (it.author.available() && it.author_._id == userIdFilter) }
                                .sortedByDescending { it.createdAt_ }
                                .map { postToMap(it, allLikes) }
                        }
                        result.success(posts)
                    }
                    "publishPost" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val caption = call.argument<String>("caption")?.trim() ?: ""
                        val mediaPath = call.argument<String>("mediaPath") ?: ""
                        val map = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val author = User.tms.get(uid) ?: throw IllegalStateException("Utilisateur introuvable")
                            val pub = Publication().apply {
                                author_ = author
                                caption_ = caption
                                mediaType_ = mediaPath // Stocke le chemin local du média
                                createdAt_ = System.currentTimeMillis()
                            }.also { it.save() }
                            postToMap(pub, emptyList())
                        }
                        emitSocial("posts")
                        result.success(map)
                    }
                    "editPost" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val postId = (call.argument<Number>("postId") ?: 0).toLong()
                        val caption = call.argument<String>("caption")?.trim() ?: ""
                        TGate.data {
                            val pub = Publication.tms.get(postId) ?: throw IllegalArgumentException("Introuvable")
                            // Règle métier : seul l'auteur modifie sa publication
                            if (!pub.author.available() || pub.author_._id != uid) {
                                throw SecurityException("Seul l'auteur peut modifier cette publication")
                            }
                            pub.caption_ = caption
                            pub.edited_ = true
                            pub.update()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "removePost" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val postId = (call.argument<Number>("postId") ?: 0).toLong()
                        TGate.data {
                            val pub = Publication.tms.get(postId) ?: return@data
                            // Règle métier : seul l'auteur supprime sa publication
                            if (!pub.author.available() || pub.author_._id != uid) {
                                throw SecurityException("Seul l'auteur peut supprimer cette publication")
                            }
                            Commentaire.tms.all().filter { it.publication.available() && it.publication_._id == postId }.forEach { it.delete() }
                            Like.tms.all().filter { it.publication.available() && it.publication_._id == postId }.forEach { it.delete() }
                            pub.delete()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "toggleLike" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val postId = (call.argument<Number>("postId") ?: 0).toLong()
                        TGate.data {
                            val pub = Publication.tms.get(postId) ?: return@data
                            val u = User.tms.get(uid) ?: return@data
                            val existing = Like.tms.all().firstOrNull {
                                it.user.available() && it.user_._id == uid &&
                                        it.publication.available() && it.publication_._id == postId
                            }
                            if (existing != null) existing.delete()
                            else Like().apply {
                                user_ = u
                                publication_ = pub
                                createdAt_ = System.currentTimeMillis()
                            }.save()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "getComments" -> {
                        val postId = (call.argument<Number>("postId") ?: 0).toLong()
                        val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            val allLikes = Like.tms.all()
                            Commentaire.tms.all()
                                .filter { it.publication.available() && it.publication_._id == postId }
                                .sortedBy { it.createdAt_ }
                                .map { commentToMap(it, allLikes) }
                        }
                        result.success(list)
                    }
                    "addComment" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val postId = (call.argument<Number>("postId") ?: 0).toLong()
                        val text = call.argument<String>("text")?.trim() ?: ""
                        val parentId = call.argument<Number>("parentId")?.toLong()
                        TGate.data {
                            val pub = Publication.tms.get(postId) ?: return@data
                            val u = User.tms.get(uid) ?: return@data
                            val parentComment = parentId?.let { Commentaire.tms.get(it) }
                            Commentaire().apply {
                                publication_ = pub
                                author_ = u
                                if (parentComment != null) parent_ = parentComment
                                content_ = text
                                createdAt_ = System.currentTimeMillis()
                            }.save()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "editComment" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                        val text = call.argument<String>("text")?.trim() ?: ""
                        TGate.data {
                            val c = Commentaire.tms.get(commentId) ?: return@data
                            // Règle métier : seul l'auteur modifie son commentaire
                            if (!c.author.available() || c.author_._id != uid) {
                                throw SecurityException("Seul l'auteur peut modifier ce commentaire")
                            }
                            c.content_ = text
                            c.edited_ = true
                            c.update()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "removeComment" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                        TGate.data {
                            val c = Commentaire.tms.get(commentId) ?: return@data
                            // Règle métier : seul l'auteur supprime son commentaire
                            if (!c.author.available() || c.author_._id != uid) {
                                throw SecurityException("Seul l'auteur peut supprimer ce commentaire")
                            }
                            c.content_ = ""
                            c.deleted_ = true
                            c.update()
                        }
                        emitSocial("posts")
                        result.success(null)
                    }
                    "toggleCommentLike" -> {
                        val uid = currentUserId ?: return@setMethodCallHandler result.error("AUTH_REQUIRED", "Connexion requise", null)
                        val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                        TGate.data {
                            val c = Commentaire.tms.get(commentId) ?: return@data
                            val u = User.tms.get(uid) ?: return@data
                            val existing = Like.tms.all().firstOrNull {
                                it.user.available() && it.user_._id == uid &&
                                        it.commentaire.available() && it.commentaire_._id == commentId
                            }
                            if (existing != null) existing.delete()
                            else Like().apply {
                                user_ = u
                                commentaire_ = c
                                createdAt_ = System.currentTimeMillis()
                            }.save()
                        }
                        emitSocial("posts")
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

        // ─── 3. MODULE MESSAGERIE UNIFIÉE (com.ngoma/messaging) ──────────────
        EventChannel(messenger, "com.ngoma/messaging/events").setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(args: Any?, events: EventChannel.EventSink?) { messagingEventSink = events }
            override fun onCancel(args: Any?) { messagingEventSink = null }
        })

        MethodChannel(messenger, "com.ngoma/messaging").setMethodCallHandler { call, result ->
            try {
                val uid = currentUserId ?: 1L
                when (call.method) {
                    "getCapabilities" -> result.success(
                        mapOf(
                            "features" to listOf("reply", "react", "edit", "deleteForMe", "deleteForEveryone", "forward", "copy", "search", "newConversation"),
                            "reactions" to listOf("heart", "laugh", "wow", "sad", "fire", "like"),
                            "editWindowSeconds" to 900,
                            "maxAttachmentBytes" to 26214400,
                            "maxTextLength" to 4000
                        )
                    )
                    "loadConversations", "loadMoreConversations" -> {
                        val search = (call.argument<String>("search") ?: "").trim().lowercase()
                        val kindFilter = call.argument<String>("kind")
                        val unreadOnly = call.argument<Boolean>("unreadOnly") ?: false
                        val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            Conversation.tms.all()
                                .filter { conv ->
                                    val isGroup = conv.isGroup_
                                    val matchesKind = kindFilter == null ||
                                            (kindFilter == "group" && isGroup) ||
                                            (kindFilter == "direct" && !isGroup)
                                    val matchesSearch = search.isEmpty() || conv.title_.lowercase().contains(search)
                                    matchesKind && matchesSearch
                                }
                                .sortedByDescending { it.updatedAt_ }
                                .map { convToMap(it, uid) }
                                .filter { !unreadOnly || ((it["unreadCount"] as Int) > 0) }
                        }
                        result.success(mapOf("items" to list, "hasMore" to false))
                    }
                    "openDirectConversation" -> {
                        val recipientId = (call.argument<Number>("recipientId") ?: 0).toLong()
                        val convMap = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val me = User.tms.get(uid) ?: User.tms.first()!!
                            val peer = User.tms.get(recipientId) ?: throw IllegalArgumentException("Destinataire introuvable")
                            val existing = Conversation.tms.all().firstOrNull { conv ->
                                !conv.isGroup_ && conv.participants_.any { it._id == me._id } && conv.participants_.any { it._id == peer._id }
                            }
                            val conv = existing ?: Conversation().apply {
                                title_ = peer.fullName_
                                service_ = "account"
                                isGroup_ = false
                                participants_ = mutableListOf(me, peer)
                                updatedAt_ = System.currentTimeMillis()
                            }.also { it.save() }
                            convToMap(conv, uid)
                        }
                        emitMessaging("conversations")
                        result.success(convMap)
                    }
                    "openConversation" -> {
                        val convId = (call.argument<Number>("conversationId") ?: 0).toLong()
                        val map = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val conv = Conversation.tms.get(convId) ?: throw IllegalArgumentException("Conversation introuvable")
                            convToMap(conv, uid)
                        }
                        result.success(map)
                    }
                    "loadMessages", "loadMoreMessages" -> {
                        val convId = (call.argument<Number>("conversationId") ?: 0).toLong()
                        val items = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            val m = Message.tms.lambda
                            val conv = Conversation.tms.get(convId) ?: return@dataResult emptyList()
                            val allReactions = MessageReaction.tms.all()
                            Message.tms.with(m).lazy().filter(m.conversation eq conv).build()
                                .sortedBy { it.createdAt_ }
                                .map { msgToMap(it, uid, allReactions) }
                        }
                        result.success(mapOf("items" to items, "hasMore" to false))
                    }
                    "prepareAttachment" -> {
                        result.success(
                            mapOf(
                                "id" to System.currentTimeMillis().toInt(),
                                "type" to (call.argument<String>("type") ?: "file"),
                                "label" to (call.argument<String>("label") ?: ""),
                                "media" to mapOf(
                                    "type" to (call.argument<String>("type") ?: "file"),
                                    "path" to (call.argument<String>("sourceUri") ?: "")
                                ),
                                "uploadState" to "ready",
                                "uploadProgress" to 1.0
                            )
                        )
                    }
                    "sendMessage" -> {
                        val convId = (call.argument<Number>("conversationId") ?: 0).toLong()
                        val text = call.argument<String>("text")?.trim() ?: ""
                        val clientMsgId = (call.argument<Number>("clientMessageId") ?: 0).toInt()
                        val replyToId = call.argument<Number>("replyToId")?.toLong()
                        val msgMap = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val conv = Conversation.tms.get(convId) ?: throw IllegalArgumentException("Conversation introuvable")
                            val sender = User.tms.get(uid) ?: User.tms.first()!!
                            // Idempotence via clientMessageId
                            if (clientMsgId != 0) {
                                val existing = Message.tms.all().firstOrNull {
                                    it.conversation.available() && it.conversation_._id == convId && it.clientMessageId_ == clientMsgId
                                }
                                if (existing != null) return@dataResult msgToMap(existing, uid, MessageReaction.tms.all())
                            }
                            val now = System.currentTimeMillis()
                            val msg = Message().apply {
                                content_ = text
                                conversation_ = conv
                                sender_ = sender
                                if (replyToId != null) replyTo_ = Message.tms.get(replyToId)
                                type_ = "text"
                                clientMessageId_ = clientMsgId
                                delivery_ = "sent"
                                createdAt_ = now
                                updatedAt_ = now
                            }.also { it.save() }

                            conv.updatedAt_ = now
                            conv.update()
                            msgToMap(msg, uid, emptyList())
                        }
                        emitMessaging("messages:$convId")
                        emitMessaging("conversations")
                        result.success(msgMap)
                    }
                    "editMessage" -> {
                        val msgId = (call.argument<Number>("messageId") ?: 0).toLong()
                        val text = call.argument<String>("text")?.trim() ?: ""
                        val updated = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val msg = Message.tms.get(msgId) ?: throw IllegalArgumentException("Message introuvable")
                            // Règle métier : seul l'auteur modifie son message (et dans les 15 min)
                            if (!msg.sender.available() || msg.sender_._id != uid) {
                                throw SecurityException("Seul l'auteur peut modifier son message")
                            }
                            if (System.currentTimeMillis() - msg.createdAt_ > 15 * 60_000L) {
                                throw SecurityException("Délai de modification dépassé")
                            }
                            msg.content_ = text
                            msg.isEdited_ = true
                            msg.updatedAt_ = System.currentTimeMillis()
                            msg.update()
                            msgToMap(msg, uid, MessageReaction.tms.all())
                        }
                        emitMessaging("messages:${updated["conversationId"]}")
                        emitMessaging("conversations")
                        result.success(updated)
                    }
                    "deleteMessage" -> {
                        val msgId = (call.argument<Number>("messageId") ?: 0).toLong()
                        val forEveryone = call.argument<Boolean>("forEveryone") ?: false
                        var convId = 0L
                        TGate.data {
                            val msg = Message.tms.get(msgId) ?: return@data
                            convId = if (msg.conversation.available()) msg.conversation_._id else 0L
                            // Règle métier : suppression pour tous réservée à l'auteur
                            if (forEveryone) {
                                if (!msg.sender.available() || msg.sender_._id != uid) {
                                    throw SecurityException("Seul l'auteur peut supprimer pour tous")
                                }
                                msg.content_ = ""
                                msg.isDeleted_ = true
                                msg.update()
                            } else {
                                msg.delete()
                            }
                        }
                        emitMessaging("messages:$convId")
                        emitMessaging("conversations")
                        result.success(null)
                    }
                    "reactToMessage" -> {
                        val msgId = (call.argument<Number>("messageId") ?: 0).toLong()
                        val key = call.argument<String>("key")
                        val updated = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                            val msg = Message.tms.get(msgId) ?: throw IllegalArgumentException("Message introuvable")
                            val u = User.tms.get(uid) ?: User.tms.first()!!
                            val existing = MessageReaction.tms.all().firstOrNull {
                                it.message.available() && it.message_._id == msgId &&
                                        it.user.available() && it.user_._id == uid
                            }
                            if (key == null) {
                                existing?.delete()
                            } else if (existing != null) {
                                existing.emoji_ = key
                                existing.update()
                            } else {
                                MessageReaction().apply {
                                    message_ = msg
                                    user_ = u
                                    emoji_ = key
                                }.save()
                            }
                            msgToMap(msg, uid, MessageReaction.tms.all())
                        }
                        emitMessaging("messages:${updated["conversationId"]}")
                        result.success(updated)
                    }
                    "markConversationRead" -> {
                        val convId = (call.argument<Number>("conversationId") ?: 0).toLong()
                        TGate.data {
                            Message.tms.all()
                                .filter { it.conversation.available() && it.conversation_._id == convId && (!it.sender.available() || it.sender_._id != uid) }
                                .forEach {
                                    it.isRead_ = true
                                    it.update()
                                }
                        }
                        emitMessaging("unread")
                        emitMessaging("conversations")
                        result.success(null)
                    }
                    "getUnreadCount" -> {
                        val count = TGate.dataResult(0) {
                            Message.tms.all().count { !it.isRead_ && (!it.sender.available() || it.sender_._id != uid) }
                        }
                        result.success(count)
                    }
                    "getUnreadCountsByKind" -> result.success(mapOf("direct" to 0, "group" to 0, "channel" to 0))
                    "searchRecipients" -> {
                        val q = (call.argument<String>("query") ?: "").trim().lowercase()
                        val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                            User.tms.all()
                                .filter { it._id != uid && (q.isEmpty() || it.fullName_.lowercase().contains(q) || it.bio_.lowercase().contains(q)) }
                                .map {
                                    mapOf(
                                        "id" to it._id.toInt(),
                                        "displayName" to it.fullName_,
                                        "subtitle" to it.bio_
                                    )
                                }
                        }
                        result.success(mapOf("items" to list, "hasMore" to false))
                    }
                    "loadOutbox" -> result.success(mapOf("items" to emptyList<Any>(), "hasMore" to false))
                    "loadPeerStatus" -> result.success(mapOf("isTyping" to false, "isOnline" to true))
                    else -> result.success(null)
                }
            } catch (e: SecurityException) {
                result.error("FORBIDDEN", e.message, null)
            } catch (e: Exception) {
                result.error("SERVER_ERROR", e.message, null)
            }
        }
    }

    // ─── Helpers de sérialisation vers les DTO Flutter ───────────────────────

    private fun buildSessionSnapshot(): Map<String, Any?> {
        val actions = listOf("explore", "message", "save", "pay", "manageAccount", "manageService")
        val uid = currentUserId
        val userObj = if (uid != null) TGate.dataResult<User?>(null) { User.tms.get(uid) } else null
        val authenticated = userObj != null

        val accessList = actions.map { action ->
            val allowed = action == "explore" || authenticated
            mapOf(
                "action" to action,
                "allowed" to allowed,
                "blocker" to if (allowed) "none" else "authentication",
                "resolutionRoute" to if (allowed) null else "/auth"
            )
        }

        val userMap = if (userObj != null) {
            val parts = userObj.fullName_.split(" ")
            mapOf(
                "id" to userObj._id.toInt(),
                "firstName" to (parts.firstOrNull() ?: ""),
                "lastName" to parts.drop(1).joinToString(" "),
                "email" to userObj.email_,
                "phone" to userObj.phone_,
                "kycStatus" to "verified",
                "preferredLanguage" to "fr",
                "activeServices" to listOf("hub", "activity")
            )
        } else null

        return mapOf(
            "status" to if (authenticated) "authenticated" else "guest",
            "user" to userMap,
            "destination" to if (authenticated) "/hub" else "/auth",
            "access" to accessList
        )
    }

    private fun userToMap(u: User): Map<String, Any?> = mapOf(
        "id" to u._id.toInt(),
        "name" to u.fullName_,
        "bio" to u.bio_,
        "joinedAt" to u.joinedAt_
    )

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

    private fun convToMap(c: Conversation, meId: Long): Map<String, Any?> {
        val msgs = Message.tms.all()
            .filter { it.conversation.available() && it.conversation_._id == c._id }
            .sortedBy { it.createdAt_ }
        val last = msgs.lastOrNull()
        val unread = msgs.count { !it.isRead_ && (!it.sender.available() || it.sender_._id != meId) }
        val peer = c.participants_.firstOrNull { it._id != meId }
        return mapOf(
            "id" to c._id.toInt(),
            "service" to c.service_.ifEmpty { "account" },
            "kind" to if (c.isGroup_) "group" else "direct",
            "peerId" to peer?._id?.toInt(),
            "title" to (peer?.fullName_ ?: c.title_),
            "subtitle" to (peer?.bio_ ?: "Conversation"),
            "lastMessage" to if (last?.isDeleted_ == true) "Message supprimé" else last?.content_,
            "lastMessageAt" to last?.let { iso(it.createdAt_) },
            "lastMessageIsMine" to (last?.sender?.available() == true && last.sender_._id == meId),
            "lastMessageDelivery" to last?.delivery_,
            "unreadCount" to unread,
            "canSend" to true,
            "features" to listOf("reply", "react", "edit", "deleteForMe", "deleteForEveryone", "search")
        )
    }

    private fun msgToMap(m: Message, meId: Long, allReactions: List<MessageReaction>): Map<String, Any?> {
        val isMine = m.sender.available() && m.sender_._id == meId
        val grouped = allReactions
            .filter { it.message.available() && it.message_._id == m._id }
            .groupBy { it.emoji_ }
            .map { (emoji, list) ->
                mapOf(
                    "key" to emoji,
                    "count" to list.size,
                    "isMine" to list.any { it.user.available() && it.user_._id == meId }
                )
            }
        val quote = if (m.replyTo.available()) {
            val q = m.replyTo_
            mapOf(
                "id" to q._id.toInt(),
                "senderLabel" to if (q.sender.available() && q.sender_._id == meId) "Vous" else (if (q.sender.available()) q.sender_.fullName_ else ""),
                "preview" to if (q.isDeleted_) "Message supprimé" else q.content_
            )
        } else null

        return mapOf(
            "id" to m._id.toInt(),
            "clientMessageId" to if (m.clientMessageId_ == 0) null else m.clientMessageId_,
            "conversationId" to if (m.conversation.available()) m.conversation_._id.toInt() else 0,
            "content" to m.content_,
            "type" to m.type_,
            "senderLabel" to if (isMine) "Moi" else (if (m.sender.available()) m.sender_.fullName_ else ""),
            "isMine" to isMine,
            "createdAt" to iso(m.createdAt_),
            "editedAt" to if (m.isEdited_) iso(m.updatedAt_) else null,
            "isDeleted" to m.isDeleted_,
            "isForwarded" to m.isForwarded_,
            "delivery" to m.delivery_,
            "replyToId" to if (m.replyTo.available()) m.replyTo_._id.toInt() else null,
            "replyTo" to quote,
            "reactions" to grouped,
            "canEdit" to (isMine && !m.isDeleted_ && (System.currentTimeMillis() - m.createdAt_ < 15 * 60_000L)),
            "canDeleteForEveryone" to (isMine && !m.isDeleted_),
            "seq" to m._id.toInt()
        )
    }
}
