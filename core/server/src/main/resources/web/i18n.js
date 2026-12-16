/* Sendo 1.4: inglés para las páginas web. El español es el texto de origen; si el navegador está en
 * inglés, se cambia por su traducción. Lo que no está aquí se queda en español (nunca se rompe nada).
 * Sin dependencias externas: el servidor pega este archivo dentro de cada página. */
(function () {
  'use strict';
  var langs = (navigator.languages && navigator.languages.length ? navigator.languages : [navigator.language || 'es']);
  var EN = /^en\b/i.test(String(langs[0] || ''));

  var D = {
    // Comunes
    '«Sin internet» es normal: todo va por esta red.': '«No internet» is normal: everything goes over this network.',
    'Cerrar': 'Close', 'Cancelar': 'Cancel', 'Guardar': 'Save', 'Crear': 'Create', 'Nombre': 'Name',
    'Buscando el móvil que sigue con el servidor': 'Looking for the phone that takes over the server',
    'Reconectando con': 'Reconnecting to', 'intento': 'attempt',
    'Puede que su móvil haya cambiado de red o se haya ido. Si tienes su QR, vuelve a escanearlo.': 'Its phone may have changed network or left. If you have its QR, scan it again.',
    'Subiendo': 'Uploading', 'de': 'of', 'subidos': 'uploaded', 'con error': 'failed',
    'Compartido por ': 'Shared by ', 'se fue. Hasta que no vuelva, no estará disponible.': 'left. Not available until they come back.',
    'En cola…': 'Queued…', 'Reintentar': 'Retry',
    'Ver': 'View', 'Opciones de': 'Options for', 'Reproducir': 'Play', 'Pausar': 'Pause', 'Atrás 10 s': 'Back 10 s', 'Adelante 10 s': 'Forward 10 s', 'Posición': 'Position', 'Foto': 'Photo', 'Pellizca o toca dos veces para ampliar.': 'Pinch or double-tap to zoom.',
    'Lista': 'List', 'Cuadros': 'Grid', 'Vista': 'View', 'Ajustes': 'Settings', 'ajustes': 'settings',
    'Nickname': 'Nickname', 'Color del nombre': 'Name color', 'Tamaño de letra': 'Text size',
    // Chat: registro, índice y sala
    'Tu nickname': 'Your nickname',
    // v2: compositor
    'Personas': 'People', 'Buscar personas': 'Search people', 'Personas en la sala': 'People in the room',
    'tú': 'you', 'escribe lo k te de la gana :D': 'write whatever you want :D', 'Tu «me»': 'Your “me”', 'sin «me»': 'no “me”',
    'Adjuntar': 'Attach', 'Citar': 'Cite', 'Cámara': 'Camera', 'Archivo': 'File', 'Citar un archivo': 'Cite a file',
    'En esta sala no se pueden subir archivos.': 'Uploads are off in this room.', 'Emojis': 'Emojis', 'Combos': 'Combos',
    'Buscar': 'Search', 'Recientes': 'Recent', 'Enviados': 'Sent', 'Sin resultados.': 'No results.', 'No cabe en el mensaje.': 'It does not fit in the message.',
    'Espera a que acabe la subida anterior.': 'Wait for the previous upload to finish.', 'Mensaje · / comandos': 'Message · / commands',
    'No uses ningún nombre reconocible (ᵕ—ᴗ—)': "Don't use a recognizable name (ᵕ—ᴗ—)",
    'Entrar': 'Enter', 'Salas': 'Rooms', 'Otros servidores': 'Other servers',
    'Chat + archivos. La sala es tuya.': 'Chat + files. The room is yours.',
    'Aforo (personas)': 'Capacity (people)',
    'fotos-de-la-fiesta': 'party-photos',
    '‹ Salir': '‹ Leave', 'Salir de la sala': 'Leave the room', 'Chat': 'Chat', 'Archivos': 'Files',
    'Archivos de la sala': 'Room files', 'Archivos de #': 'Files of #', 'Crear sala': 'Create room', 'Mensaje': 'Message', 'El anfitrión se ha ido. Pasando al siguiente móvil…': 'The host left. Moving to the next phone…', 'El servidor se ha cerrado: ya no queda nadie con Sendo para seguir.': 'The server has closed: nobody with Sendo is left to carry on.', 'No encuentro al siguiente servidor. Si tienes su QR, escanéalo.': 'Cannot find the next server. If you have its QR, scan it.', 'El servidor ha vuelto.': 'The server is back.', 'QR para que otro se una': 'QR so others can join', 'Enviar': 'Send',
    'Descargar QR': 'Download QR', '[privado]': '[private]', 'Chat privado': 'Private chat', 'Privado de ': 'Private from ', 'Tú: ': 'You: ', 'Privados': 'Private chats', 'Mensaje privado': 'Private message',
    'Este enlace ya no vale. Escanea el QR de nuevo.': 'This link is no longer valid. Scan the QR again.',
    'Subes como': 'Uploading as',
    'Sin conexión: espera un momento.': 'No connection: wait a moment.',
    'Ese nickname no vale: de 2 a 20 letras o números, sin espacios.': 'That nickname is not valid: 2 to 20 letters or numbers, no spaces.',
    'dentro': 'in', 'subidas': 'uploads', 'subidas · sala': 'uploads · room', 'sin subidas · sala': 'no uploads · room', 'privada': 'private', 'puente': 'bridge',
    'Ayuda y velocidad': 'Help and speed', 'Te responde el bot': 'The bot answers you',
    'Sin mensajes todavía. ': 'No messages yet. ', 'Otro servidor de esta red': 'Another server on this network',
    'En otro servidor de la red': 'On another server of the network',
    'Quien lo escanee (ya en esta red) entra en la sala privada. /invitar nueva lo anula.': 'Whoever scans it (already on this network) gets into the private room. /invite new cancels it.',
    'Lleva directo a la sala.': 'Takes you straight to the room.',
    'Ayuda de Sendo': 'Sendo help',
    // Mensajes del servidor de chat
    'Mensaje no válido.': 'Invalid message.', 'El servidor está lleno.': 'The server is full.',
    'Mensaje demasiado largo.': 'Message too long.', 'Vas muy rápido: espera un momento.': 'Too fast: wait a moment.',
    'No estás en esa sala.': 'You are not in that room.',
    'Ese nickname no vale: 2 a 20 letras o números.': 'That nickname is not valid: 2 to 20 letters or numbers.',
    'Escribe /me y lo que haces, dentro de una sala.': 'Type /me and what you do, inside a room.',
    'Entra primero en una sala.': 'Join a room first.',
    'Eso se hace dentro de una sala tuya.': 'That is done inside a room of yours.',
    'No hay nadie con ese nickname.': 'Nobody has that nickname.',
    'No puedes echar a esa persona.': 'You cannot remove that person.',
    'Escribe /subidas si, /subidas no o /subidas general.': 'Type /uploads yes, /uploads no or /uploads default.',
    'Escribe /privada si o /privada no.': 'Type /private yes or /private no.',
    'Escribe /puente si o /puente no.': 'Type /bridge yes or /bridge no.',
    'La sala es privada: solo con invitación.': 'The room is private: invitation only.',
    'La sala es pública.': 'The room is public.',
    'Una sala privada no cruza el puente.': 'A private room does not cross the bridge.',
    'Sala enlazada con otras redes por el puente.': 'Room linked with other networks through the bridge.',
    'La sala ya no cruza el puente.': 'The room no longer crosses the bridge.',
    'En este servidor no se pueden crear salas.': 'Rooms cannot be created on this server.',
    'Nombre de sala no válido: de 2 a 24 letras o números.': 'Invalid room name: 2 to 24 letters or numbers.',
    'No caben más salas en este servidor.': 'No room for more rooms on this server.',
    'Escribe el nombre de la sala, por ejemplo /join #fiesta.': 'Type the room name, for example /join #party.',
    'Escribe /msg nick texto.': 'Type /msg nick text.',
    'Ya se pueden subir archivos a esta sala (ajuste general del servidor).': 'Files can now be uploaded to this room (server-wide setting).',
    'Ya se pueden subir archivos a esta sala (ajuste propio de la sala).': 'Files can now be uploaded to this room (this room\'s own setting).',
    'Las subidas de esta sala están cerradas (ajuste general del servidor).': 'Uploads to this room are closed (server-wide setting).',
    'Las subidas de esta sala están cerradas (ajuste propio de la sala).': 'Uploads to this room are closed (this room\'s own setting).',
    'Solo el host de la sala puede hacer eso.': 'Only the room host can do that.',
    'Solo el host de la sala y sus moderadores pueden hacer eso.': 'Only the room host and their moderators can do that.',
    // Bot de #ayuda
    '¿Te va lenta la descarga?': 'Is the download slow?', '¿Quieres que otro se una?': 'Want someone else to join?',
    '¿Cómo funcionan las salas?': 'How do rooms work?', '¿Quieres que otro se una a la red?': 'Want someone else to join the network?',
    'Mide tu velocidad y mira qué hacer.': 'Measure your speed and see what to do.',
    'Los QR y los pasos, para enseñarlos.': 'The QR codes and the steps, to show them.',
    'Chat estilo IRC con su biblioteca de archivos.': 'IRC-style chat with its own file library.',
    'Comandos': 'Commands', 'Escribe /comandos aquí o en cualquier sala.': 'Type /commands here or in any room.',
    'Abre la prueba de velocidad:': 'Open the speed test:', 'Así se une alguien a la red:': 'This is how someone joins the network:',
    'Así funcionan las salas:': 'This is how rooms work:',
    'No te he entendido. Escribe /comandos para ver lo que puedo hacer.': 'I did not get that. Type /commands to see what I can do.',
    '/salas: ver las salas\n/join #sala: entrar en una sala\n/part: salir de la sala\n/crear #nombre [aforo]: crear una sala tuya (chat + archivos)\n/nick nombre: cambiar tu nickname\n/me acción: contar lo que haces\n/msg nick texto: mensaje privado\n/who: quién está en la sala\nSi la sala es tuya: /topic texto, /limit n, /kick nick, /ban nick, /unban nick, /mod nick, /unmod nick, /subidas si|no|general, /privada si|no, /invitar, /puente si|no, /cerrar\nEn #ayuda: /lento, /unirse, /salas':
      '/rooms: list the rooms\n/join #room: join a room\n/part: leave the room\n/create #name [capacity]: create a room of yours (chat + files)\n/nick name: change your nickname\n/me action: say what you are doing\n/msg nick text: private message\n/who: who is in the room\nIf the room is yours: /topic text, /limit n, /kick nick, /ban nick, /unban nick, /mod nick, /unmod nick, /uploads yes|no|default, /private yes|no, /invite, /bridge yes|no, /close\nIn #ayuda: /slow, /share, /irc',
    // Páginas de ayuda
    '‹ Volver al chat': '‹ Back to chat', 'Ayuda · Sendo': 'Help · Sendo',
    'Enséñale esta pantalla. Primero se conecta a la Wi-Fi y luego abre Sendo con el segundo QR, desde la cámara del móvil. No hace falta instalar nada.': 'Show them this screen. First they join the Wi-Fi, then they open Sendo with the second QR, from the phone camera. Nothing to install.',
    '1. Conéctate a la Wi-Fi': '1. Join the Wi-Fi', '1. Conéctate a la misma Wi-Fi': '1. Join the same Wi-Fi',
    'Pide el nombre y la contraseña de la red a quien la ha montado.': 'Ask whoever set up the network for its name and password.',
    '2. Abre Sendo': '2. Open Sendo',
    'Su móvil dirá «sin conexión a internet»: es normal, todo va por esta red local.': 'Their phone will say «no internet connection»: that is normal, everything goes over this local network.',
    'Mide tu velocidad con el servidor de Sendo. No sale nada a internet: los datos van y vuelven por esta red.': 'Measure your speed with the Sendo server. Nothing goes to the internet: data goes back and forth over this network.',
    'Medir ahora': 'Measure now', 'Bajada': 'Download', 'Subida': 'Upload', 'Midiendo…': 'Measuring…', 'Medir otra vez': 'Measure again',
    'Va bien. Si una descarga concreta va lenta, puede que mucha gente esté descargando a la vez.': 'Looks good. If one download is slow, many people may be downloading at once.',
    'Va regular. Acércate un poco a la antena para mejorar.': 'So-so. Move a bit closer to the access point.',
    'Va lenta. Acércate a la antena o cambia de sitio: es lo que más ayuda.': 'Slow. Move closer to the access point or change spots: that helps the most.',
    'No se pudo medir. ¿Sigues conectado a la Wi-Fi de la fiesta?': 'Could not measure. Are you still on the party Wi-Fi?',
    // Biblioteca
    'archivos compartidos': 'shared files', 'Buscar por nombre': 'Search by name', 'Ordenar': 'Sort',
    'Más recientes': 'Newest', 'Nombre (A–Z)': 'Name (A–Z)', 'Nombre (Z–A)': 'Name (Z–A)',
    'Tamaño (mayor)': 'Size (largest)', 'Tamaño (menor)': 'Size (smallest)', 'Filtrar por tipo': 'Filter by type',
    'Descargar todo': 'Download all', 'Subir archivos': 'Upload files',
    'Tu nickname (se verá junto a lo que subas)': 'Your nickname (shown next to what you upload)',
    'Por ejemplo: neo': 'For example: neo', 'Elegir archivos': 'Choose files',
    'Todo': 'All', 'Fotos': 'Photos', 'Vídeos': 'Videos', 'Audio': 'Audio', 'Documentos': 'Documents', 'Otros': 'Other',
    'tamaño desconocido': 'unknown size', '✓ Descargado': '✓ Downloaded', 'Subido por ': 'Uploaded by ',
    'Host': 'Host', 'Descargar otra vez': 'Download again', 'Descargar': 'Download',
    // v2: citas, menciones y menú de cada persona
    'ya no está': 'is gone', 'te ha mencionado en #': 'mentioned you in #',
    'Ningún archivo coincide. Busca por nombre, etiqueta, persona, tipo o «hoy».': 'No file matches. Search by name, label, person, type or “today”.',
    'Nadie coincide.': 'Nobody matches.', 'Citar un archivo de la sala': 'Cite a file of the room',
    'Mencionar a alguien': 'Mention someone', 'host de la sala': 'room host', 'moderador': 'moderator',
    'Ver archivos': 'See files', 'Mencionar': 'Mention', 'Expulsar de la sala': 'Kick from the room',
    'Bloquear en la sala': 'Ban from the room', '¿Seguro?': 'Sure?', 'Enviar al chat': 'Send to chat',
    'Archivos de': 'Files of', 'Ver todos': 'See all', 'Imagen': 'Image',
    'Toca para responder en privado': 'Tap to reply privately',
    'Todavía no hay archivos. Espera a que se añadan o sube los tuyos.': 'No files yet. Wait for them to be added or upload yours.',
    'Todavía no hay archivos. Aparecerán aquí en cuanto se añadan.': 'No files yet. They will show up here as soon as they are added.',
    'Ningún archivo coincide con la búsqueda.': 'No file matches the search.',
    'Este enlace ha caducado o se ha cerrado. Pide a quien comparte que genere uno nuevo.': 'This link has expired or was closed. Ask the person sharing to make a new one.',
    'Escribe primero tu nickname': 'Type your nickname first', 'Subiendo…': 'Uploading…', 'Demasiado grande.': 'Too large.',
    'Subido.': 'Uploaded.', 'Se cortó la conexión.': 'The connection dropped.',
    'Quien comparte no permite subir archivos.': 'The person sharing does not allow uploads.',
    'El archivo es demasiado grande.': 'The file is too large.',
    'No queda espacio en el móvil que comparte.': 'The sharing phone is out of space.',
    'Falta el nombre del archivo o tu nickname.': 'The file name or your nickname is missing.'
  };

  // Frases con datos dentro (nicks, salas, números). El dato se copia tal cual.
  var P = [
    [/^Ya existe #(.+)\.$/, '#$1 already exists.'],
    [/^Ya tienes (\d+) salas\.$/, 'You already have $1 rooms.'],
    [/^No existe #(.+)\. Puedes crearla con \/crear #.+\.$/, '#$1 does not exist. You can create it with /create #$1.'],
    [/^No puedes entrar en #(.+)\.$/, 'You cannot join #$1.'],
    [/^#(.+) es privada: necesitas una invitación\.$/, '#$1 is private: you need an invitation.'],
    [/^#(.+) está llena\.$/, '#$1 is full.'],
    [/^(.+) ha entrado\.$/, '$1 joined.'],
    [/^(.+) ha salido\.$/, '$1 left.'],
    [/^(.+) se ha ido\.$/, '$1 is gone.'],
    [/^(.+) no está conectado\.$/, '$1 is not connected.'],
    [/^(.+) ahora es (.+)\.$/, '$1 is now $2.'],
    [/^(.+) ha sido bloqueado\.$/, '$1 was banned.'],
    [/^(.+) ha sido expulsado\.$/, '$1 was kicked.'],
    [/^(.+) puede volver a entrar\.$/, '$1 can come back in.'],
    [/^(.+) es moderador\.$/, '$1 is a moderator.'],
    [/^(.+) ya no es moderador\.$/, '$1 is no longer a moderator.'],
    [/^Tema: \(sin tema\)$/, 'Topic: (no topic)'],
    [/^Tema: ([\s\S]*)$/, 'Topic: $1'],
    [/^Aforo: (\d+) personas\.$/, 'Capacity: $1 people.'],
    [/^El aforo va de (\d+) a (\d+)\.$/, 'Capacity goes from $1 to $2.'],
    [/^No conozco \/(.+)\. Escribe \/comandos\.$/, 'I do not know /$1. Type /commands.'],
    [/^Invitación a #(.+)$/, 'Invitation to #$1'],
    [/^QR de #(.+)$/, 'QR for #$1'],
    [/^Te han expulsado de #(.+)$/, 'You were kicked from #$1'],
    [/^Te han bloqueado en #(.+)$/, 'You were banned from #$1'],
    [/^Se ha cerrado #(.+)$/, '#$1 was closed'],
    [/^Has salido de #(.+)$/, 'You left #$1'],
    [/^Privado de ([^:]+): ([\s\S]*)$/, 'Private from $1: $2'],
    [/^\[privado\] ([\s\S]*)$/, '[private] $1'],
    [/^de (.+)$/, 'by $1'],
    [/^Descargar todo \((.+)\)$/, 'Download all ($1)'],
    [/^Máximo (.+) por archivo\.$/, '$1 max per file.'],
    [/^Color (#[0-9a-fA-F]+)$/, 'Color $1'],
    [/^Red: (.+)$/, 'Network: $1'],
    [/^Contraseña: (.+)$/, 'Password: $1']
  ];

  // Comandos de las herramientas: en inglés se enseñan sus alias (el servidor entiende los dos).
  var CMD = {
    '/comandos': '/commands', '/lento': '/slow', '/unirse': '/share', '/salas': '/rooms', '/invitar': '/invite',
    '/privada si': '/private yes', '/privada no': '/private no', '/puente si': '/bridge yes', '/puente no': '/bridge no',
    '/subidas si': '/uploads yes', '/subidas no': '/uploads no', '/subidas general': '/uploads default', '/cerrar': '/close', '/crear ': '/create '
  };

  function t(s) {
    if (!EN || typeof s !== 'string') return s;
    if (Object.prototype.hasOwnProperty.call(D, s)) return D[s];
    for (var i = 0; i < P.length; i++) if (P[i][0].test(s)) return s.replace(P[i][0], P[i][1]);
    return s;
  }

  function cmd(c) { return EN && Object.prototype.hasOwnProperty.call(CMD, c) ? CMD[c] : c; }

  // Traduce el texto fijo de la página. Solo cambia nodos cuyo texto entero está en el diccionario.
  function dom(root) {
    if (!EN) return;
    var walker = document.createTreeWalker(root || document.body, NodeFilter.SHOW_TEXT, null);
    var n;
    while ((n = walker.nextNode())) {
      var tag = n.parentNode && n.parentNode.nodeName;
      if (tag === 'SCRIPT' || tag === 'STYLE') continue;
      var raw = n.nodeValue, key = raw.trim();
      if (!key) continue;
      var out = t(key);
      if (out !== key) n.nodeValue = raw.replace(key, out);
    }
    document.title = t(document.title);
    var attrs = ['placeholder', 'aria-label', 'title'];
    var all = (root || document.body).querySelectorAll('[placeholder],[aria-label],[title]');
    for (var i = 0; i < all.length; i++) {
      for (var j = 0; j < attrs.length; j++) {
        var v = all[i].getAttribute(attrs[j]);
        if (v && Object.prototype.hasOwnProperty.call(D, v)) all[i].setAttribute(attrs[j], D[v]);
      }
    }
    // Páginas de ayuda: bloques en los dos idiomas.
    var es = document.querySelectorAll('.l-es'), en = document.querySelectorAll('.l-en');
    for (var k = 0; k < es.length; k++) es[k].hidden = true;
    for (var m = 0; m < en.length; m++) en[m].hidden = false;
  }

  if (EN) document.documentElement.lang = 'en';
  window.sendoI18n = { en: EN, t: t, cmd: cmd, dom: dom };
})();
