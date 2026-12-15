// Emojis y combos del panel del chat. Colección propia de Sendo, inspirada en emojicombos.com (no copiada de allí).
// Sin dependencias ni red: se pega dentro de la página donde pone la marca de emojis.
// Solo emojis de Unicode 12 o anteriores, para que se vean en Android antiguos.
window.SENDO_EMOJIS = {
  emojis: [
    {
      id: 'caras', es: 'Caras', en: 'Faces',
      items: '😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 ' +
        '🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 ' +
        '😟 🙁 😮 😲 😳 🥺 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 💀 💩 🤡 👻 👽 🤖 ' +
        '😺 😸 😹 😻 😼 🙀 😿 😾'
    },
    {
      id: 'gestos', es: 'Gestos y personas', en: 'Gestures and people',
      items: '👋 🤚 🖐️ ✋ 🖖 👌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ ' +
        '💅 💪 🦵 🦶 👂 👃 🧠 👀 👅 👄 👶 🧒 👦 👧 🧑 👱 👨 👩 🧓 👴 👵 🙋 🙆 🙅 🤷 🤷‍♀️ 🤦 🤦‍♂️ 🙇 💁 ' +
        '🧏 🕺 💃 👯 🤳'
    },
    {
      id: 'corazones', es: 'Corazones y símbolos', en: 'Hearts and symbols',
      items: '❤️ 🧡 💛 💚 💙 💜 🤎 🖤 🤍 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ♥️ 💯 💢 💥 💫 💦 💨 💬 💭 💤 ✨ ' +
        '⭐ 🌟 ⚡ 🔥 ✅ ❌ ❗ ❓ ‼️ ⁉️ ➕ ➖ ✔️ ♻️ ⚠️ 🚫 🎵 🎶 ☮️ ☯️ ♾️ 🔴 🟠 🟡 🟢 🔵 🟣 ⚪ ⚫ 🆗 ' +
        '🆒 🆕 🆘'
    },
    {
      id: 'naturaleza', es: 'Animales y naturaleza', en: 'Animals and nature',
      items: '🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦉 🦇 🐺 🐴 🦄 🐝 🦋 ' +
        '🐌 🐞 🐢 🐍 🦖 🐙 🦀 🐠 🐬 🐳 🦈 🐘 🦒 🦥 🦔 🐾 🌵 🌲 🌴 🌱 🍀 🍁 🍂 🌷 🌹 🌻 🌸 🍄 🌎 🌙 ' +
        '🌞 ⛅ 🌧️ ❄️ ⛄ 🌈 🌊'
    },
    {
      id: 'comida', es: 'Comida y bebida', en: 'Food and drink',
      items: '🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🍆 🥕 🌽 🌶️ 🥦 🧄 🥔 🍞 🥐 🧀 🥚 🍳 🥓 ' +
        '🥞 🧇 🍗 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜 🍣 🍱 🍤 🍚 🍦 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 🍿 ☕ 🍵 🧃 ' +
        '🥤 🍺 🍻 🥂 🍷 🍹'
    },
    {
      id: 'actividades', es: 'Actividades y fiesta', en: 'Activities and party',
      items: '⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🏒 ⛳ 🏹 🎣 🥊 🛹 ⛸️ 🎿 🏂 🏋️ 🤸 🚴 🏊 🧘 🏆 🥇 🥈 🥉 🏅 🎉 ' +
        '🎊 🎈 🎁 🎀 🎄 🎃 🎆 🎇 🧨 🎮 🕹️ 🎲 🧩 ♟️ 🎯 🎳 🎤 🎧 🎸 🎹 🥁 🎺 🎻 🎬 🎨 🎭 🪁'
    },
    {
      id: 'viajes', es: 'Viajes y lugares', en: 'Travel and places',
      items: '🚗 🚕 🚙 🚌 🏎️ 🚓 🚑 🚒 🚚 🚜 🛴 🚲 🛵 🏍️ 🚨 🚆 🚇 🚊 ✈️ 🛫 🛬 🚀 🛸 🚁 ⛵ 🚤 🚢 ⚓ ⛽ 🚦 ' +
        '🗺️ 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ 🏖️ 🏝️ 🏜️ 🌋 ⛰️ 🏔️ 🏕️ ⛺ 🏠 🏡 🏢 🏥 🏫 ⛪ 🌃 🌆 🌉 🌅'
    },
    {
      id: 'objetos', es: 'Objetos', en: 'Objects',
      items: '⌚ 📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💾 💿 📷 📸 📹 🎥 📞 📺 📻 ⏰ ⌛ 🔋 🔌 💡 🔦 🕯️ 💸 💵 💰 💳 💎 🔧 🔨 ' +
        '🛠️ ⚙️ 🧲 🔑 🗝️ 🚪 🛋️ 🛏️ 🧸 📦 ✉️ 📩 📝 📁 📅 📌 📎 ✂️ 🔒 🔓 📚 📖 🔖 ✏️ 🔍 🎒 👓 🕶️ 👕 👖 ' +
        '👗 👟 👑 💍 🧳 ☂️'
    }
  ],
  combos: [
    {
      id: 'caritas', es: 'Caritas', en: 'Kaomoji',
      items: [
        { t: '(ᵕ—ᴗ—)', k: 'tranquilo calma feliz calm happy' },
        { t: '(｡•̀ᴗ-)✧', k: 'guiño listo wink smart' },
        { t: '¯\\_(ツ)_/¯', k: 'ni idea encogerse da igual shrug whatever' },
        { t: '(◕‿◕)', k: 'sonrisa smile' },
        { t: '(＾▽＾)', k: 'alegre contento happy joy' },
        { t: '(ง •̀_•́)ง', k: 'lucha vamos pelea fight go' },
        { t: '(╯°□°)╯︵ ┻━┻', k: 'enfado mesa rabia angry table flip' },
        { t: '┬─┬ノ( º _ ºノ)', k: 'calma mesa ordenar calm table' },
        { t: '(¬‿¬)', k: 'pícaro sospecha smug sly' },
        { t: 'ʕ•ᴥ•ʔ', k: 'oso bear' },
        { t: '(ಠ_ಠ)', k: 'mirada desaprobar disapproval stare' },
        { t: '( ˘ω˘ )', k: 'sueño relajado sleepy relaxed' },
        { t: '(⊙_⊙)', k: 'sorpresa sorprendido surprised shock' },
        { t: '(づ｡◕‿‿◕｡)づ', k: 'abrazo hug' },
        { t: '(•‿•)', k: 'sonrisa simple smile' },
        { t: 'ヽ(°〇°)ﾉ', k: 'grito sorpresa scream wow' },
        { t: '(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧', k: 'magia emoción brillo magic excited sparkle' },
        { t: '(˶ᵔ ᵕ ᵔ˶)', k: 'tierno mono cute soft' }
      ]
    },
    {
      id: 'saludo', es: 'Saludos', en: 'Greetings',
      items: [
        { t: '👋😄', k: 'hola hello hi' },
        { t: 'ヾ(＾∇＾)', k: 'hola saludo hi wave' },
        { t: '(•◡•)/', k: 'hola hi wave' },
        { t: '👋 ¡Hola! ✨', k: 'hola hello' },
        { t: '🙋👋', k: 'aquí presente here hi' },
        { t: '(^_^)/', k: 'hola saludo hi' },
        { t: '👋😊🌞', k: 'buenos días good morning' },
        { t: '☀️☕😊', k: 'buenos días café good morning coffee' },
        { t: '🤝😊', k: 'encantado trato nice to meet you deal' },
        { t: '(ﾟ▽ﾟ)/', k: 'hey hola hi' },
        { t: '👋😢', k: 'adiós bye goodbye' },
        { t: '(｡•́︿•̀｡)👋', k: 'adiós triste sad bye' },
        { t: '✌️😎', k: 'paz chao peace later' },
        { t: '🙏😊', k: 'gracias thanks thank you' },
        { t: '💐🙏', k: 'gracias mil thanks a lot' },
        { t: '(◠‿◠)ノ', k: 'adiós chao bye' }
      ]
    },
    {
      id: 'amor', es: 'Amor', en: 'Love',
      items: [
        { t: '❤️✨', k: 'amor brillo love' },
        { t: '💕💞💓', k: 'corazones amor hearts love' },
        { t: '(♡˙︶˙♡)', k: 'enamorado amor in love' },
        { t: '(｡♥‿♥｡)', k: 'enamorado in love crush' },
        { t: '😍💘', k: 'flechazo crush love' },
        { t: '💌💋', k: 'carta beso love letter kiss' },
        { t: '(づ￣ ³￣)づ', k: 'beso abrazo kiss hug' },
        { t: '😘💕', k: 'beso kiss' },
        { t: '🥰🌹', k: 'amor rosa love rose' },
        { t: '💑❤️', k: 'pareja couple' },
        { t: '🌹💝🌹', k: 'regalo amor gift love' },
        { t: '(っ˘з(˘⌣˘ )', k: 'beso pareja kiss couple' },
        { t: '💖 ᵗᵉ ᵃᵐᵒ 💖', k: 'te amo te quiero i love you' },
        { t: '♡( ◡‿◡ )', k: 'cariño affection' },
        { t: '🤍🤎🖤', k: 'corazones colores hearts' },
        { t: '💔😢', k: 'corazón roto broken heart' },
        { t: '🧸💗', k: 'tierno peluche cute teddy' },
        { t: '(˘︶˘).｡*♡', k: 'soñar amor dreamy love' }
      ]
    },
    {
      id: 'fiesta', es: 'Fiesta', en: 'Party',
      items: [
        { t: '🎉🥳🎊', k: 'fiesta celebrar party celebrate' },
        { t: '🎂🎈🎁', k: 'cumpleaños birthday' },
        { t: '🥂✨', k: 'brindis cheers toast' },
        { t: '🍻🎶', k: 'cervezas música beers music' },
        { t: '💃🕺🎶', k: 'bailar dance' },
        { t: 'ヽ(⌐■_■)ノ♪♬', k: 'bailar música dance music' },
        { t: '┏(＾0＾)┛┗(＾0＾)┓', k: 'bailar baile dance' },
        { t: '🎆🎇✨', k: 'fuegos artificiales fireworks' },
        { t: '🎤🎶😄', k: 'karaoke cantar sing' },
        { t: '\\(＾▽＾)/', k: 'celebrar hurra yay' },
        { t: '🏆🥇🎉', k: 'ganamos victoria win victory' },
        { t: '🎃👻', k: 'halloween miedo spooky' },
        { t: '🎄🎅🎁', k: 'navidad christmas' },
        { t: '🥳🎂🕯️', k: 'cumpleaños velas birthday candles' },
        { t: '🎮🍕🥤', k: 'noche de juegos gaming night' },
        { t: '✨(ﾉ≧∀≦)ﾉ✨', k: 'fiesta emoción party excited' }
      ]
    },
    {
      id: 'noche', es: 'Buenas noches', en: 'Good night',
      items: [
        { t: '🌙✨💫', k: 'luna noche moon night' },
        { t: '😴💤', k: 'dormir sueño sleep' },
        { t: '🌙😴⭐', k: 'buenas noches good night' },
        { t: '(－_－) zzZ', k: 'dormir sleep zzz' },
        { t: '(￣o￣) . z Z', k: 'dormir roncar snore sleep' },
        { t: '🛏️🧸💤', k: 'cama sueño bed sleep' },
        { t: '🌌🌠', k: 'estrellas cielo stars sky' },
        { t: '⭐🌙⭐', k: 'noche estrellas night stars' },
        { t: '🦉🌙', k: 'búho noche owl night' },
        { t: '(˘ω˘)💤', k: 'siesta nap' },
        { t: '🌜 buenas noches 🌛', k: 'buenas noches good night' },
        { t: '🥱😪', k: 'cansado sueño tired sleepy' },
        { t: '✨🌙 dulces sueños ✨', k: 'dulces sueños sweet dreams' },
        { t: '🕯️📖🌙', k: 'leer noche read night' },
        { t: '🌃🎧', k: 'ciudad noche música city night music' }
      ]
    },
    {
      id: 'comida', es: 'Comida', en: 'Food',
      items: [
        { t: '🍕🍕🍕', k: 'pizza' },
        { t: '🍔🍟🥤', k: 'hamburguesa comida rápida burger fast food' },
        { t: '☕🥐', k: 'desayuno café breakfast coffee' },
        { t: '🍜(˘▽˘)っ', k: 'ramen fideos noodles' },
        { t: '🍣🥢', k: 'sushi' },
        { t: '🌮🌯🌶️', k: 'tacos mexicano picante mexican spicy' },
        { t: '🍰☕', k: 'merienda tarta cake coffee' },
        { t: '🍩🍩🤤', k: 'donuts antojo craving' },
        { t: '🍿🎬', k: 'palomitas cine popcorn movie' },
        { t: '😋🍝', k: 'pasta rico yummy' },
        { t: '🍓🍌🍇', k: 'fruta fruit' },
        { t: '🥗💪', k: 'sano ensalada healthy salad' },
        { t: '🍦☀️', k: 'helado verano ice cream summer' },
        { t: '(っ˘ڡ˘ς)', k: 'rico ñam yummy' },
        { t: '🍫🍪🥛', k: 'dulces galletas sweets cookies' },
        { t: '🍷🧀', k: 'vino queso wine cheese' }
      ]
    },
    {
      id: 'naturaleza', es: 'Naturaleza', en: 'Nature',
      items: [
        { t: '🌸🌿🦋', k: 'primavera flores spring flowers' },
        { t: '🌊🏄☀️', k: 'playa surf beach' },
        { t: '🏔️🌲🏕️', k: 'montaña acampar mountain camping' },
        { t: '🌻🐝', k: 'girasol abeja sunflower bee' },
        { t: '🍂🍁🍄', k: 'otoño autumn fall' },
        { t: '❄️⛄❄️', k: 'invierno nieve winter snow' },
        { t: '🌈☁️', k: 'arcoíris rainbow' },
        { t: '🌧️☔', k: 'lluvia rain' },
        { t: '🌵☀️🦎', k: 'desierto calor desert hot' },
        { t: '🌴🍹🌅', k: 'vacaciones atardecer vacation sunset' },
        { t: '🐚🌊🐠', k: 'mar sea ocean' },
        { t: '🌷🌼🌹', k: 'flores flowers' },
        { t: '🍀✨', k: 'suerte trébol luck clover' },
        { t: '🌳🐿️', k: 'bosque ardilla forest squirrel' },
        { t: '⛈️⚡', k: 'tormenta storm' },
        { t: '🌍💚', k: 'planeta tierra earth planet' }
      ]
    },
    {
      id: 'animales', es: 'Animales', en: 'Animals',
      items: [
        { t: 'ฅ^•ﻌ•^ฅ', k: 'gato cat' },
        { t: '(=^･ω･^=)', k: 'gato miau cat meow' },
        { t: '🐶🦴', k: 'perro hueso dog bone' },
        { t: 'U・ᴥ・U', k: 'perro dog' },
        { t: '🐰🥕', k: 'conejo zanahoria bunny rabbit' },
        { t: '🐼🎋', k: 'panda bambú bamboo' },
        { t: '🦊🍂', k: 'zorro fox' },
        { t: '🐧❄️', k: 'pingüino penguin' },
        { t: '🐸☕', k: 'rana té frog tea' },
        { t: '🦄🌈✨', k: 'unicornio unicorn' },
        { t: '🐝🌼', k: 'abeja bee' },
        { t: '🐙🌊', k: 'pulpo octopus' },
        { t: '🐢💨', k: 'tortuga prisa turtle hurry' },
        { t: '🐈💤', k: 'gato dormido sleeping cat' },
        { t: '>°)))彡', k: 'pez fish' },
        { t: '🦖🌋', k: 'dinosaurio dinosaur' }
      ]
    },
    {
      id: 'tristeza', es: 'Tristeza', en: 'Sadness',
      items: [
        { t: '(╥﹏╥)', k: 'llorar triste cry sad' },
        { t: '(ಥ﹏ಥ)', k: 'llorar cry' },
        { t: '😢💧', k: 'lágrima tear' },
        { t: '(｡•́︿•̀｡)', k: 'triste pena sad' },
        { t: '😞🌧️', k: 'día gris mal día bad day' },
        { t: '(っ- ‸ - ς)', k: 'decepción disappointed' },
        { t: '💔😭', k: 'desamor heartbroken' },
        { t: '(T_T)', k: 'llorar cry' },
        { t: '🥺👉👈', k: 'tímido porfa shy please' },
        { t: '(´；ω；`)', k: 'llorar emocionado tears' },
        { t: '😔☕', k: 'bajón down' },
        { t: '(｡ŏ﹏ŏ)', k: 'preocupado worried' },
        { t: '😩📚', k: 'agobio estudiar stressed study' },
        { t: '😰💦', k: 'nervios nervous' },
        { t: '(-_-;)', k: 'incómodo awkward' }
      ]
    },
    {
      id: 'animo', es: 'Ánimo', en: 'Cheer up',
      items: [
        { t: '💪😤', k: 'fuerza ánimo strong' },
        { t: '🔥🔥🔥', k: 'fuego genial fire lit' },
        { t: '✨ tú puedes ✨', k: 'tú puedes ánimo you can do it' },
        { t: '👏👏👏', k: 'aplausos applause' },
        { t: '⭐ ¡genial! ⭐', k: 'genial great' },
        { t: '🚀📈', k: 'éxito subir success' },
        { t: '(ง\'̀-\'́)ง', k: 'a por ello go for it' },
        { t: '🙌✨', k: 'bien hecho well done yay' },
        { t: '💯✅', k: 'perfecto perfect' },
        { t: '🤞🍀', k: 'suerte good luck' },
        { t: '(•̀ᴗ•́)و', k: 'vamos sí go yes' },
        { t: '👊😎', k: 'vamos crack lets go' },
        { t: '🌟 lo lograste 🌟', k: 'lo lograste you did it' },
        { t: '🤗💛', k: 'abrazo apoyo hug support' },
        { t: '🎯✔️', k: 'objetivo meta target goal' },
        { t: '☀️ ¡a por el día!', k: 'motivación día motivation day' },
        { t: '🧠⚡', k: 'idea cerebro brainstorm' }
      ]
    }
  ]
};
