package io.github.verdux0.sendo

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts

/**
 * El selector de varios archivos del sistema. Para audio («Audio» en el menú de adjuntar del chat)
 * empieza en la carpeta Música del móvil; si ese móvil no la tiene, el selector abre donde siempre.
 */
class PickFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply {
            if (input.contentEquals(ShareKind.AUDIO.mimes)) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(STORAGE, MUSIC))
            }
        }

    private companion object {
        const val STORAGE = "com.android.externalstorage.documents"
        const val MUSIC = "primary:Music"
    }
}
