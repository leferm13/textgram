/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import org.json.JSONObject;

/** El JavaScript que la app agrega a las páginas. No lee lo que dicen ni lo manda a ningún lado. */
final class WebScripts {

    /**
     * Corre antes que el código de cada página, para que funcionen las descargas.
     *
     * Muchos sitios, entre ellos WhatsApp Web, arman el archivo dentro de la página y mandan descargar una dirección «blob:» que
     * borran enseguida. WebView avisa de la descarga, pero no sabe leer esa dirección ni dice el nombre del archivo. Por eso aquí se
     * recuerdan, por medio minuto, los archivos que la página va armando y sus últimos enlaces de descarga.
     */
    static final String DOWNLOADS =
        "(function () {" +
        "  if (window.__feraga || !window.URL || !URL.createObjectURL) return;" +
        "  var files = new Map(), links = [], create = URL.createObjectURL;" +
        "  Object.defineProperty(window, '__feraga', {value: {files: files, links: links}});" +
        "  URL.createObjectURL = function (object) {" +
        "    var url = create.call(URL, object);" +
        "    if (object instanceof Blob) {" +
        "      files.set(url, object);" +
        "      setTimeout(function () { files.delete(url); }, 30000);" +
        "    }" +
        "    return url;" +
        "  };" +
        "  function remember(link) {" +
        "    if (link) { links.unshift(link); links.length = Math.min(links.length, 5); }" +
        "  }" +
        "  window.addEventListener('click', function (event) {" +
        "    var target = event.target;" +
        "    remember(target && target.closest && target.closest('a[download]'));" +
        "  }, true);" +
        "  var name = Object.getOwnPropertyDescriptor(HTMLAnchorElement.prototype, 'download');" +
        "  Object.defineProperty(HTMLAnchorElement.prototype, 'download', {" +
        "    get: name.get," +
        "    set: function (value) { name.set.call(this, value); remember(this); }," +
        "    configurable: true, enumerable: true" +
        "  });" +
        "})();";

    /** La vista de computadora: la página se acomoda a lo ancho, como hace Chrome, aunque pida el ancho del teléfono. */
    static final String DESKTOP =
        "(function () {" +
        "  function widen() {" +
        "    var tag = document.querySelector('meta[name=\"viewport\"]');" +
        "    if (tag && tag.getAttribute('content') !== 'width=980') tag.setAttribute('content', 'width=980');" +
        "  }" +
        "  new MutationObserver(function (list, observer) {" +
        "    widen();" +
        "    if (document.readyState !== 'loading') observer.disconnect();" +
        "  }).observe(document, {childList: true, subtree: true});" +
        "  document.addEventListener('DOMContentLoaded', widen);" +
        "  window.addEventListener('load', widen);" +
        "})();";

    /** El nombre que la página le puso a lo que mandó descargar, y si la página pasa por un service worker. */
    static String describe(String url) {
        return "(function (url) {" +
            "  var links = window.__feraga ? window.__feraga.links : [], name = '';" +
            "  for (var i = 0; i < links.length && !name; i++) if (links[i].href === url) name = links[i].download;" +
            "  return JSON.stringify({name: name, worker: !!(navigator.serviceWorker && navigator.serviceWorker.controller)});" +
            "})(" + JSONObject.quote(url) + ")";
    }

    /** Empieza a leer un archivo desde dentro de la página. Se recoge por pedazos, con next(). */
    static String read(int job, String url) {
        return "(function (url) {" +
            "  var known = window.__feraga && window.__feraga.files.get(url);" +
            "  var job = {state: 0, at: 0}, step = 786432;" + // múltiplo de 3: cada pedazo se decodifica por separado
            "  if (!window.__feragaJobs) Object.defineProperty(window, '__feragaJobs', {value: {}});" +
            "  window.__feragaJobs[" + job + "] = job;" +
            "  function read() {" +
            "    if (job.at >= job.blob.size) { job.state = 2; return; }" +
            "    var reader = new FileReader();" +
            "    reader.onload = function () { job.part = reader.result.slice(reader.result.indexOf(',') + 1); job.state = 1; };" +
            "    reader.onerror = function () { job.state = -1; };" +
            "    reader.readAsDataURL(job.blob.slice(job.at, job.at + step));" +
            "    job.at += step;" +
            "  }" +
            "  job.next = function () {" +
            "    if (job.state !== 1) return job.state;" +
            "    var part = job.part;" +
            "    job.part = null; job.state = 0;" +
            "    read();" +
            "    return part;" +
            "  };" +
            "  (known ? Promise.resolve(known) : fetch(url, {credentials: 'include'}).then(function (response) {" +
            "    if (!response.ok) throw response.status;" +
            "    return response.blob();" +
            "  })).then(function (blob) { job.blob = blob; read(); }).catch(function () { job.state = -1; });" +
            "})(" + JSONObject.quote(url) + ")";
    }

    /** El siguiente pedazo en base64, 0 si todavía no está listo, 2 si ya no hay más o -1 si no se pudo. */
    static String next(int job) {
        return "window.__feragaJobs && window.__feragaJobs[" + job + "] ? window.__feragaJobs[" + job + "].next() : -1";
    }

    static String forget(int job) {
        return "window.__feragaJobs && delete window.__feragaJobs[" + job + "]";
    }

    private WebScripts() {
    }
}
