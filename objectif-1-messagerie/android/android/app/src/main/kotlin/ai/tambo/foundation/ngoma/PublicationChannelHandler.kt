package ai.tambo.foundation.ngoma

import ai.tambo.foundation.ngoma.models.Commentaire
import ai.tambo.foundation.ngoma.models.Like
import ai.tambo.foundation.ngoma.models.Publication
import ai.tambo.tmodeler.field.media.utils.TFile
import ai.tambo.tmodeler.model.TBaseModel
import ai.tambo.tmodeler.ms.TmsGb
import ai.tambo.tmodeler.ms.data.TdataLoader
import ai.tambo.tmodeler.ms.filter.TFilterBuilder
import ai.tambo.tmodeler.scheduler.RW
import ai.tambo.tmodeler.scheduler.TGate
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.time.ZoneId
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime

class PublicationChannelHandler(
    private val context: Context,
    messenger: BinaryMessenger
) : MethodChannel.MethodCallHandler {

    private val channel = MethodChannel(messenger, "com.ngoma/social")
    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        channel.setMethodCallHandler(this)
    }

    private fun <T : TBaseModel> fetchAll(tms: TmsGb<T>): List<T> {
        val fb = TFilterBuilder().apply {
            tableFields = tms.tableAllFields()
            fieldsKeys = tms.allFieldsKeys()
        }.select().from(tms.name())
        return TdataLoader.get(tms, fb).toList()
    }

    private fun persistMediaFile(sourcePath: String): String {
        if (sourcePath.isEmpty()) return ""
        val src = File(sourcePath)
        if (!src.exists()) return sourcePath
        val mediaDir = File(context.filesDir, "ngoma_publications").apply { mkdirs() }
        val dest = File(mediaDir, "${System.currentTimeMillis()}_${src.name}")
        if (src.absolutePath != dest.absolutePath) {
            src.copyTo(dest, overwrite = true)
        }
        return dest.absolutePath
    }

    private fun nowKotlin(): LocalDateTime =
        java.time.LocalDateTime.now().toKotlinLocalDateTime()

    private fun LocalDateTime?.toEpochMillis(): Long {
        if (this == null) return System.currentTimeMillis()
        return this.toJavaLocalDateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun replySuccess(result: MethodChannel.Result, data: Any?) {
        mainHandler.post { result.success(data) }
    }

    private fun replyError(result: MethodChannel.Result, msg: String?) {
        mainHandler.post { result.error("TMODELER_SOCIAL_ERROR", msg, null) }
    }
    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "loadAll" -> {
                TGate.data("social_read", RW.READ, { e -> replyError(result, e.message) }) {
                    val pubs = fetchAll(Publication.tms)
                    val comments = fetchAll(Commentaire.tms)
                    val likes = fetchAll(Like.tms)
                    Log.d("NGomaSocial", "loadAll -> pubs=${pubs.size}, comments=${comments.size}, likes=${likes.size}")

                    val postList = pubs.map { p ->
                        val pid = p.id_
                        val postLikes = likes
                            .filter { it.postId_ == pid && it.commentId_ == 0L }
                            .map { it.userId_.toInt() }
                        mapOf(
                            "id" to pid.toInt(),
                            "authorId" to p.authorId_.toInt(),
                            "caption" to p.caption_,
                            "mediaPath" to p.media_.path(),
                            "time" to p.createdAt_.toEpochMillis(),
                            "edited" to p.edited_,
                            "likes" to postLikes
                        )
                    }

                    val commentList = comments.map { c ->
                        val cid = c.id_
                        val commentLikes = likes
                            .filter { it.commentId_ == cid }
                            .map { it.userId_.toInt() }
                        mapOf(
                            "id" to cid.toInt(),
                            "postId" to c.postId_.toInt(),
                            "authorId" to c.authorId_.toInt(),
                            "text" to c.content_,
                            "time" to c.createdAt_.toEpochMillis(),
                            "parentId" to if (c.parentId_ > 0L) c.parentId_.toInt() else null,
                            "edited" to c.edited_,
                            "deleted" to c.deleted_,
                            "likes" to commentLikes
                        )
                    }

                    replySuccess(result, mapOf("posts" to postList, "comments" to commentList))
                }
            }

            "publish" -> {
                val authorId = (call.argument<Number>("authorId") ?: 1).toLong()
                val caption = call.argument<String>("caption") ?: ""
                val rawMediaPath = call.argument<String>("mediaPath") ?: ""
                val savedMediaPath = persistMediaFile(rawMediaPath)
                val now = nowKotlin()

                TGate.data(Publication.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val pub = Publication()
                    pub.authorId_ = authorId
                    pub.caption_ = caption
                    if (savedMediaPath.isNotEmpty() && File(savedMediaPath).exists()) {
                        pub.media_ = TFile(savedMediaPath)
                        pub.mediaType_ = if (savedMediaPath.matches(Regex(".*\\.(jpe?g|png|gif|webp|bmp|heic)$", RegexOption.IGNORE_CASE))) "image" else "video"
                    }
                    pub.createdAt_ = now
                    pub.edited_ = false
                    pub.save(false)
                    Log.d("NGomaSocial", "publish saved id=${pub.id_}, media=${pub.media_.path()}")

                    replySuccess(
                        result,
                        mapOf(
                            "id" to pub.id_.toInt(),
                            "authorId" to authorId.toInt(),
                            "caption" to pub.caption_,
                            "mediaPath" to pub.media_.path(),
                            "time" to now.toEpochMillis(),
                            "edited" to false,
                            "likes" to emptyList<Int>()
                        )
                    )
                }
            }

            "editPost" -> {
                val postId = (call.argument<Number>("postId") ?: 0).toLong()
                val caption = call.argument<String>("caption") ?: ""
                TGate.data(Publication.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val pub = fetchAll(Publication.tms).firstOrNull { it.id_ == postId }
                    if (pub != null) {
                        pub.caption_ = caption
                        pub.edited_ = true
                        pub.update()
                    }
                    replySuccess(result, true)
                }
            }

            "removePost" -> {
                val postId = (call.argument<Number>("postId") ?: 0).toLong()
                TGate.data(Publication.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val pub = fetchAll(Publication.tms).firstOrNull { it.id_ == postId }
                    pub?.delete(false)
                    replySuccess(result, true)
                }
            }

            "toggleLike" -> {
                val postId = (call.argument<Number>("postId") ?: 0).toLong()
                val userId = (call.argument<Number>("userId") ?: 1).toLong()
                TGate.data(Like.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val existing = fetchAll(Like.tms)
                        .firstOrNull { it.postId_ == postId && it.userId_ == userId && it.commentId_ == 0L }

                    if (existing != null) {
                        existing.delete(false)
                    } else {
                        val like = Like()
                        like.userId_ = userId
                        like.postId_ = postId
                        like.createdAt_ = nowKotlin()
                        like.save(false)
                    }
                    replySuccess(result, true)
                }
            }

            "addComment" -> {
                val postId = (call.argument<Number>("postId") ?: 0).toLong()
                val authorId = (call.argument<Number>("authorId") ?: 1).toLong()
                val text = call.argument<String>("text") ?: ""
                val parentId = (call.argument<Number>("parentId")?.toLong()) ?: 0L
                val now = nowKotlin()

                TGate.data(Commentaire.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val c = Commentaire()
                    c.postId_ = postId
                    c.authorId_ = authorId
                    c.parentId_ = parentId
                    c.content_ = text
                    c.createdAt_ = now
                    c.edited_ = false
                    c.deleted_ = false
                    c.save(false)

                    replySuccess(
                        result,
                        mapOf(
                            "id" to c.id_.toInt(),
                            "postId" to postId.toInt(),
                            "authorId" to authorId.toInt(),
                            "text" to text,
                            "time" to now.toEpochMillis(),
                            "parentId" to if (parentId > 0L) parentId.toInt() else null,
                            "edited" to false,
                            "deleted" to false,
                            "likes" to emptyList<Int>()
                        )
                    )
                }
            }

            "editComment" -> {
                val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                val text = call.argument<String>("text") ?: ""
                TGate.data(Commentaire.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val c = fetchAll(Commentaire.tms).firstOrNull { it.id_ == commentId }
                    if (c != null) {
                        c.content_ = text
                        c.edited_ = true
                        c.update()
                    }
                    replySuccess(result, true)
                }
            }

            "removeComment" -> {
                val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                TGate.data(Commentaire.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val c = fetchAll(Commentaire.tms).firstOrNull { it.id_ == commentId }
                    if (c != null) {
                        c.content_ = ""
                        c.deleted_ = true
                        c.update()
                    }
                    replySuccess(result, true)
                }
            }

            "toggleCommentLike" -> {
                val commentId = (call.argument<Number>("commentId") ?: 0).toLong()
                val userId = (call.argument<Number>("userId") ?: 1).toLong()
                TGate.data(Like.tms.name(), RW.WRITE, { e -> replyError(result, e.message) }) {
                    val existing = fetchAll(Like.tms)
                        .firstOrNull { it.commentId_ == commentId && it.userId_ == userId }

                    if (existing != null) {
                        existing.delete(false)
                    } else {
                        val like = Like()
                        like.userId_ = userId
                        like.commentId_ = commentId
                        like.createdAt_ = nowKotlin()
                        like.save(false)
                    }
                    replySuccess(result, true)
                }
            }

            else -> result.notImplemented()
        }
    }
}
