// Iconos de tipos de archivo (v2). Misma línea que el resto de Sendo: trazo blanco fino sobre negro
// y un punto de color que dice la familia (verde, el de la marca, para lo que no tiene uno propio).
// Los documentos son una hoja con la esquina doblada, un dibujo dentro y la extensión en mono.
// Todo son constantes: los datos del usuario (el nombre) solo deciden qué icono se elige.
(function () {
  'use strict';
  var SVG = 'http://www.w3.org/2000/svg';
  // Hoja con la esquina doblada (viewBox 40×40).
  var PAGE = 'M10 4h14l7 7v25H10z M24 4v7h7';
  var FAMILIES = {
    foto: { color: '#4fe08a', path: 'M5 10h30v22H5z M5 28l9-9 7 7 4-4 10 10 M27 16a2.2 2.2 0 1 0 0.1 0' },
    video: { color: '#ff9f6b', path: 'M5 12h23v17H5z M28 17l7-4v15l-7-4 M14 17v7l5-3.5z' },
    audio: { color: '#c79bff', path: 'M16 10v17 M16 27a4 4 0 1 1-4-4 M16 10l15-4v17 M31 23a4 4 0 1 1-4-4' },
    pdf: { color: '#ff7a70', page: true, path: 'M14 15h12 M14 19h12 M14 23h7' },
    doc: { color: '#7ab8ff', page: true, path: 'M14 14h12 M14 17.5h12 M14 21h12 M14 24.5h8' },
    hoja: { color: '#4fe08a', page: true, path: 'M14 14h12v12H14z M14 18h12 M14 22h12 M19 14v12' },
    pres: { color: '#f2c25b', page: true, path: 'M13.5 14h13v9h-13z M20 23v3 M17 26h6' },
    texto: { color: '#c9d1ca', page: true, path: 'M14 14h12 M14 18h12 M14 22h12' },
    codigo: { color: '#9df0bd', page: true, path: 'M17 15l-4 4.5 4 4.5 M23 15l4 4.5-4 4.5 M21.5 13.5l-3 12' },
    zip: { color: '#d6b27a', page: true, path: 'M17 4v3h2v3h-2v3h2v3h-2v3 M16 20h4v5h-4z' },
    apk: { color: '#4fe08a', path: 'M12 6h16v28H12z M12 10h16 M12 29h16 M19 31.5h2 M17 17l3 3 3-3 M20 13v7' },
    libro: { color: '#e8a0c8', path: 'M20 10c-4-2-9-2-14 0v22c5-2 10-2 14 0 4-2 9-2 14 0V10c-5-2-10-2-14 0z M20 10v22' },
    fuente: { color: '#c9d1ca', page: true, path: 'M13.5 26l4-11 4 11 M15 22h5 M23 19.5a2.6 2.6 0 1 1 0 5.2 2.6 2.6 0 0 1 0-5.2z M25.6 19.5v6.5' },
    disco: { color: '#9fb4c8', path: 'M20 6a14 14 0 1 1 0 28 14 14 0 0 1 0-28z M20 16a4 4 0 1 1 0 8 4 4 0 0 1 0-8z M20 10a10 10 0 0 1 10 10' },
    programa: { color: '#9fb4c8', path: 'M5 9h30v22H5z M5 14h30 M8.5 11.5h1 M11.5 11.5h1 M14 20l4 3-4 3 M20 26h6' },
    diseno: { color: '#ff9fd0', page: true, path: 'M20 13l5 6-5 8-5-8z M20 13v7 M20 21.5a1.2 1.2 0 1 0 0.1 0' },
    contacto: { color: '#7ab8ff', path: 'M7 8h26v24H7z M20 13a4 4 0 1 1 0 8 4 4 0 0 1 0-8z M13 28c1-4 4-6 7-6s6 2 7 6' },
    calendario: { color: '#ff7a70', path: 'M7 10h26v22H7z M7 16h26 M13 6v7 M27 6v7 M12 21h3 M18.5 21h3 M25 21h3 M12 26h3 M18.5 26h3' },
    modelo: { color: '#9df0bd', path: 'M20 5l13 7.5v15L20 35 7 27.5v-15z M7 12.5l13 7.5 13-7.5 M20 20v15' },
    web: { color: '#7ab8ff', path: 'M20 6a14 14 0 1 1 0 28 14 14 0 0 1 0-28z M6 20h28 M20 6c-5 5-5 23 0 28 M20 6c5 5 5 23 0 28' },
    otro: { color: '#4fe08a', path: 'M6 14l14-7 14 7v14l-14 7-14-7z M6 14l14 7 14-7 M20 21v14' }
  };
  // Extensión → familia. Lo que no esté aquí lo decide el tipo que da el servidor (foto, vídeo…).
  var EXT = {};
  function add(family, list) { list.split(' ').forEach(function (e) { EXT[e] = family; }); }
  add('foto', 'jpg jpeg png gif webp heic heif avif bmp tif tiff dng raw cr2 nef arw');
  add('video', 'mp4 mkv mov avi webm m4v 3gp wmv flv mpg mpeg ts');
  add('audio', 'mp3 m4a aac ogg oga opus flac wav wma amr mid midi');
  add('pdf', 'pdf');
  add('doc', 'doc docx odt rtf pages');
  add('hoja', 'xls xlsx ods csv tsv numbers');
  add('pres', 'ppt pptx odp key');
  add('texto', 'txt md log nfo srt vtt');
  add('codigo', 'js mjs ts kt kts java py c h cpp hpp cs go rs rb php swift sh bat ps1 json xml yml yaml toml ini sql gradle');
  add('zip', 'zip rar 7z tar gz tgz bz2 xz zst');
  add('apk', 'apk apks xapk aab');
  add('libro', 'epub mobi azw azw3 fb2 cbz cbr');
  add('fuente', 'ttf otf woff woff2');
  add('disco', 'iso img dmg vhd');
  add('programa', 'exe msi deb rpm appimage jar');
  add('diseno', 'psd ai sketch fig xd svg eps indd afdesign');
  add('contacto', 'vcf');
  add('calendario', 'ics');
  add('modelo', 'stl obj fbx glb gltf 3mf blend');
  add('web', 'html htm url webloc');
  var BY_KIND = { foto: 'foto', video: 'video', audio: 'audio', documento: 'doc', otro: 'otro' };

  function ext(name) {
    var m = /\.([A-Za-z0-9]{1,9})$/.exec(String(name || ''));
    return m ? m[1].toLowerCase() : '';
  }
  /** La familia de un archivo por su extensión; si no se conoce, por el tipo del servidor. */
  function family(name, kind) { return EXT[ext(name)] || BY_KIND[kind] || 'otro'; }

  /** Un icono SVG listo para poner en la página. [name] y [kind] son los del archivo. */
  function make(name, kind, cls) {
    var key = family(name, kind);
    var f = FAMILIES[key];
    var svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('viewBox', '0 0 40 40');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    svg.setAttribute('class', 'ficon' + (cls ? ' ' + cls : ''));
    svg.setAttribute('data-familia', key);
    var p = document.createElementNS(SVG, 'path');
    p.setAttribute('d', (f.page ? PAGE + ' ' : '') + f.path);
    p.setAttribute('fill', 'none');
    p.setAttribute('stroke', '#eef2ee');
    p.setAttribute('stroke-width', '1.3');
    p.setAttribute('stroke-linejoin', 'round');
    p.setAttribute('stroke-linecap', 'round');
    svg.appendChild(p);
    var dot = document.createElementNS(SVG, 'circle');
    dot.setAttribute('cx', '35'); dot.setAttribute('cy', '6'); dot.setAttribute('r', '2.5');
    dot.setAttribute('fill', f.color);
    svg.appendChild(dot);
    var e = ext(name);
    if (f.page && e) {
      // La extensión bajo el dibujo, como la etiqueta de una carpeta: pdf, docx, kt…
      var t = document.createElementNS(SVG, 'text');
      t.setAttribute('x', '20.5'); t.setAttribute('y', '33');
      t.setAttribute('text-anchor', 'middle');
      t.setAttribute('font-size', e.length > 3 ? '5' : '6');
      t.setAttribute('font-family', 'ui-monospace, Menlo, Consolas, monospace');
      t.setAttribute('fill', f.color);
      t.textContent = e.slice(0, 4);
      svg.appendChild(t);
    }
    return svg;
  }

  window.SendoIcons = { family: family, make: make, color: function (key) { return (FAMILIES[key] || FAMILIES.otro).color; } };
})();
