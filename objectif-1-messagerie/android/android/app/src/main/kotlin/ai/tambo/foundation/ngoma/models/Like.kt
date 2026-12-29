package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.IntField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Like : TModel<Like>() {
    var userId = IntField().default(1)
    var postId = IntField().default(0)
    var commentId = IntField().default(0)
    var createdAt = TimeField()

    @TMignore var userId_ by userId
    @TMignore var postId_ by postId
    @TMignore var commentId_ by commentId
    @TMignore var createdAt_ by createdAt

    companion object {
        val tms by lazy { Tms(Like::class) }
    }
}
