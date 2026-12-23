package ai.tambo.foundation.ngoma.models

import ai.tambo.tmodeler.field.advanced.BoolField
import ai.tambo.tmodeler.field.advanced.TimeField
import ai.tambo.tmodeler.field.common.IntField
import ai.tambo.tmodeler.field.common.TextField
import ai.tambo.tmodeler.field.media.FileField
import ai.tambo.tmodeler.model.TMignore
import ai.tambo.tmodeler.model.TModel
import ai.tambo.tmodeler.ms.Tms

class Publication : TModel<Publication>() {
    var authorId = IntField().default(1)
    var caption = TextField().default("")
    var media = FileField()
    var mediaType = TextField().default("")
    var createdAt = TimeField()
    var edited = BoolField().default(false)

    @TMignore var authorId_ by authorId
    @TMignore var caption_ by caption
    @TMignore var media_ by media
    @TMignore var mediaType_ by mediaType
    @TMignore var createdAt_ by createdAt
    @TMignore var edited_ by edited

    companion object {
        val tms by lazy { Tms(Publication::class) }
    }
}
