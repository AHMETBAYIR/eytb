package dev.eytb.net

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cronet.CronetDataSource
import org.chromium.net.CronetEngine
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Media3 için Cronet tabanlı [DataSource.Factory].
 *
 * Nerede kullanılır ve neden:
 * - **Oynatma** (`:playback`): googlevideo segmentleri bu yoldan iner. QUIC + HTTP/2
 *   çoğullama, mobil ağda başlama gecikmesini ve takılmayı azaltır.
 * - **İndirme** (`:download`): Range istekleri aynı motordan geçer; bağlantı havuzu
 *   iki parça arasında paylaşılır.
 *
 * `CronetDataSource` `Range` başlığını ve yeniden denemeyi kendisi yönetir, ama
 * **URL ömrünü yönetmez**: googlevideo URL'leri ~6 saat sonra 403 verir. 403'te
 * yeniden çözümleme çağıranın (kapı + `refreshUrl`) işidir.
 */
object CronetMediaSources {

    private val executor: Executor = Executors.newCachedThreadPool()

    /**
     * Her `createDataSource()` çağrısı taze bir kaynak döndürür (Media3 sözleşmesi),
     * ama hepsi aynı motoru ve dolayısıyla aynı bağlantı havuzunu paylaşır.
     */
    fun dataSourceFactory(engine: () -> CronetEngine): DataSource.Factory =
        DataSource.Factory { CronetDataSource.Factory(engine(), executor).createDataSource() }
}
