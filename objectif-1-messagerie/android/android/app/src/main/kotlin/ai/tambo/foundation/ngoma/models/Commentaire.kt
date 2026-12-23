package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.IntField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Commentaire : TModel<Commentaire>() {
    var postId = IntField().default(0)
    var authorId = IntField().default(1)
    var parentId = IntField().default(0)
    var content = TextField().default("")
    var createdAt = TimeField()
    var edited = BoolField().default(false)
    var deleted = BoolField().default(false)

    @TMignore var postId_ by postId
    @TMignore var authorId_ by authorId
    @TMignore var parentId_ by parentId
    @TMignore var content_ by content
    @TMignore var createdAt_ by createdAt
    @TMignore var edited_ by edited
    @TMignore var deleted_ by deleted

    companion object {
        val tms by lazy { Tms(Commentaire::class) }
    }
}
