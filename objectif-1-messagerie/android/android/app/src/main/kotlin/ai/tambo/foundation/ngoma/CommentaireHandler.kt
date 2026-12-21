package ai.tambo.foundation.ngoma

import ai.tambo.foundation.ngoma.models.Commentaire
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Publication
import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.field.operation.eq
import ai.tambo.tmodeler.ms.ext.filter
import ai.tambo.tmodeler.ms.ext.lazy
import ai.tambo.tmodeler.thread.TGate
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

object CommentaireHandler {

    fun handle(
        call: MethodCall,
        result: MethodChannel.Result,
        currentUserId: Long,
        onChanged: (postId: Long) -> Unit
    ): Boolean {
        try {
            when (call.method) {
                // 1. LIRE tous les commentaires (et réponses) d'une publication
                "getComments" -> {
                    val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                    val list = TGate.dataResult<List<Map<String, Any?>>>(emptyList()) {
                        val pub = Publication.tms.get(postId) ?: return@dataResult emptyList()
                        val allLikes = Like.tms.all()
                        val c = Commentaire.tms.lambda
                        Commentaire.tms.with(c).lazy()
                            .filter(c.publication eq pub)
                            .build()
                            .sortedBy { it.createdAt_ }
                            .map { toMap(it, allLikes) }
                    }
                    result.success(list)
                    return true
                }

                // 2. CRÉER un commentaire ou une réponse (1 niveau)
                "addComment" -> {
                    val postId = (call.argument<Number>("postId") ?: 0L).toLong()
                    val text = call.argument<String>("text")?.trim() ?: ""
                    val parentId = call.argument<Number>("parentId")?.toLong()

                    if (text.isEmpty()) {
                        result.error("VALIDATION_FAILED", "Le commentaire ne peut pas être vide.", null)
                        return true
                    }

                    val createdMap = TGate.dataResult<Map<String, Any?>>(emptyMap()) {
                        val pub = Publication.tms.get(postId)
                            ?: throw IllegalArgumentException("Publication introuvable")
                        val author = User.tms.get(currentUserId) ?: User().apply {
                            fullName_ = "Utilisateur #$currentUserId"
                            joinedAt_ = System.currentTimeMillis()
                        }.also { it.save() }

                        // Règle 1 niveau : si parentId pointe déjà vers une réponse, on rattache au parent racine
                        val rawParent = parentId?.let { Commentaire.tms.get(it) }
                        val rootParent = if (rawParent != null && rawParent.parent.available()) {
                            rawParent.parent_
                        } else {
                            rawParent
                        }

                        val comment = Commentaire().apply {
                            publication_ = pub
                            author_ = author
                            if (rootParent != null) parent_ = rootParent
                            content_ = text
                            createdAt_ = System.currentTimeMillis()
                            edited_ = false
                            deleted_ = false
                        }.also { it.save() }

                        toMap(comment, emptyList())
                    }
                    onChanged(postId)
                    result.success(createdMap)
                    return true
                }

                // 3. MODIFIER un commentaire (Règle métier : auteur uniquement)
                "editComment" -> {
                    val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                    val text = call.argument<String>("text")?.trim() ?: ""

                    if (text.isEmpty()) {
                        result.error("VALIDATION_FAILED", "Le commentaire ne peut pas être vide.", null)
                        return true
                    }

                    var postId = 0L
                    TGate.data {
                        val comment = Commentaire.tms.get(commentId)
                            ?: throw IllegalArgumentException("Commentaire introuvable")

                        if (!comment.author.available() || comment.author_._id != currentUserId) {
                            throw SecurityException("Seul l'auteur peut modifier ce commentaire.")
                        }
                        if (comment.deleted_) {
                            throw IllegalStateException("Impossible de modifier un commentaire supprimé.")
                        }

                        postId = if (comment.publication.available()) comment.publication_._id else 0L
                        comment.content_ = text
                        comment.edited_ = true
                        comment.update()
                    }
                    onChanged(postId)
                    result.success(null)
                    return true
                }

                // 4. SUPPRIMER un commentaire (Règle métier : auteur uniquement)
                "removeComment" -> {
                    val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                    var postId = 0L
                    TGate.data {
                        val comment = Commentaire.tms.get(commentId)
                            ?: throw IllegalArgumentException("Commentaire introuvable")

                        if (!comment.author.available() || comment.author_._id != currentUserId) {
                            throw SecurityException("Seul l'auteur peut supprimer ce commentaire.")
                        }

                        postId = if (comment.publication.available()) comment.publication_._id else 0L
                        val hasReplies = Commentaire.tms.all().any {
                            it.parent.available() && it.parent_._id == commentId && !it.deleted_
                        }

                        // Supprimer les likes associés à ce commentaire
                        Like.tms.all()
                            .filter { it.commentaire.available() && it.commentaire_._id == commentId }
                            .forEach { it.delete() }

                        if (hasReplies) {
                            // Suppression logique pour préserver les réponses enfants
                            comment.content_ = ""
                            comment.deleted_ = true
                            comment.update()
                        } else {
                            // Suppression physique si aucune réponse active
                            comment.delete()
                        }
                    }
                    onChanged(postId)
                    result.success(null)
                    return true
                }

                // 5. AIMER / NE PLUS AIMER un commentaire
                "toggleCommentLike" -> {
                    val commentId = (call.argument<Number>("commentId") ?: 0L).toLong()
                    var postId = 0L
                    TGate.data {
                        val comment = Commentaire.tms.get(commentId) ?: return@data
                        val user = User.tms.get(currentUserId) ?: User().apply {
                            fullName_ = "Utilisateur #$currentUserId"
                            joinedAt_ = System.currentTimeMillis()
                        }.also { it.save() }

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
                    onChanged(postId)
                    result.success(null)
                    return true
                }

                else -> return false
            }
        } catch (e: SecurityException) {
            result.error("FORBIDDEN", e.message, null)
            return true
        } catch (e: Exception) {
            result.error("SERVER_ERROR", e.message, null)
            return true
        }
    }

    fun toMap(c: Commentaire, allLikes: List<Like>): Map<String, Any?> {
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
