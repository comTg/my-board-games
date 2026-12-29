// 16 × 16 卡带图标，与掌机棋室使用相同的整数网格。
const icon = (() => {
  const ink = '#242039', milk = '#fff4d6', gold = '#ffd25d', pink = '#ff928a';
  const path = (color, d) => `<path fill="${color}" d="${d}"/>`;
  const eyes = path(ink, 'M4 7h2v3H4zM10 7h2v3h-2z');
  const muzzle = path(milk, 'M5 10h6v1h1v2h-2v1H6v-1H4v-2h1z') + path(ink, 'M7 10h2v2H7z');
  const head = (fur) => path(fur, 'M4 3h8v1h2v2h1v5h-1v2h-2v1H4v-1H2v-2H1V6h1V4h2z');
  const ears = (fur) => path(fur, 'M1 2h4v4H1zM11 2h4v4h-4z') + path('#b66454', 'M2 3h2v2H2zM12 3h2v2h-2z');
  const tiger = ears('#ffa840') + head('#ffa840') + path('#ffca62', 'M4 4h8v2H4z') +
    path(ink, 'M7 3h2v3H7zM4 3h1v2H4zM11 3h1v2h-1zM1 7h2v1H1zM13 7h2v1h-2zM1 10h2v1H1zM13 10h2v1h-2z') + eyes + muzzle;
  const animals = [null,
    path('#cea8cf', 'M1 2h5v1h1v4H5v1H1V7H0V3h1zM10 2h5v1h1v4h-1v1h-4V7H9V3h1z') + path(pink, 'M1 3h4v3H1zM11 3h4v3h-4z') + path('#e0cde5','M6 4h4v1h2v2h1v5h-2v2H5v-2H3V7h1V5h2z') + eyes + path(pink, 'M7 11h2v2H7z'),
    path('#fff1c9','M2 1h2v1h1v1h1v2H2zM10 3h1V2h1V1h2v4h-4z') + head('#fff1c9') + path('#e59970', 'M5 3h2v3H5zM8 3h2v2H8zM1 10h2v1H1zM13 10h2v1h-2z') + eyes + path(pink, 'M7 10h2v2H7z'),
    head('#efb674') + path('#925337', 'M1 3h4v2H3v5H0V5h1zM11 3h4v2h1v5h-3V5h-2zM9 5h3v6H9z') + eyes + muzzle,
    path('#8998bb', 'M1 1h2v1h2v2H1zM11 2h2V1h2v3h-4z') + head('#8998bb') + path('#e7eafa', 'M2 6h3v1h1v1h1v2h2V8h1V7h1V6h3v6h-2v1h-2v1H6v-1H4v-1H2z') + eyes + muzzle,
    ears(gold) + head(gold) + path('#965031', 'M4 4h2v1H4zM7 5h2v1H7zM10 4h2v1h-2zM2 7h1v2H2zM13 7h1v2h-1zM3 11h1v1H3zM12 11h1v1h-1z') + eyes + muzzle,
    tiger,
    path('#bf552f', 'M5 0h6v1h3v2h2v9h-2v2h-3v2H5v-2H2v-2H0V3h2V1h3z') + path('#ffbb51', 'M6 3h4v1h2v2h1v5h-2v2H5v-2H3V6h1V4h2z') + eyes + muzzle,
    path('#98a9d3', 'M0 4h1V3h3v2h8V3h3v1h1v8h-3v-1H3v1H0z') + path('#c7d5eb', 'M5 2h6v1h1v9H9v2h2v1H7v-3H4V3h1z') + eyes + path(milk,'M4 10h2v3H4zM10 10h2v3h-2z')
  ];
  const icons = {
    jungle: tiger,
    boxes: path('#c17b46', 'M4 1h8v3H4zM3 5h10v1h1v7h-1v1h-2v1H5v-1H3v-1H2V6h1z') + path('#ffb734', 'M3 6h10v6h-2v1H4v-1H3z') + path(milk, 'M3 3h10v2H3zM4 7h1v3H4zM8 7h2v1h1v2h-1v1H8v-1H7V8h1z') + path(gold, 'M3 5h10v2h-1v2h-1V6H7v2H6V6H3z'),
    kalah: path('#ac5d46','M0 4h16v9H0z') + path('#efae72','M1 3h14v1h1v7H0V4h1z') + path('#793e3c','M1 5h2v5H1zM13 5h2v5h-2zM4 4h8v3H4zM4 8h8v3H4z') + path('#85eac6','M5 4h2v2H5zM9 8h2v2H9zM13 6h2v2h-2z') + path(milk,'M1 7h2v2H1zM9 4h2v2H9zM5 8h2v2H5z'),
    planes: path('#78b4f3', 'M7 1h2v2h1v3h2v1h2v1h2v3h-2v-1h-4v2h1v1h1v2H4v-2h1v-1h1v-2H2v1H0V8h2V7h2V6h2V3h1z') + path('#e7f8ff', 'M7 1h2v12H7zM1 8h14v1H1zM4 13h8v1H4z') + path('#3a5591','M7 4h2v3H7z') + path(pink,'M1 8h2v2H1zM13 8h2v2h-2zM7 13h2v2H7z'),
    banqi: path('#9066ab', 'M1 1h9v12H1z') + path('#e0b1ff', 'M2 2h7v9H2z') + path('#704ba0', 'M3 3h5v7H3z') + path('#995350', 'M6 4h9v12H6z') + path('#ffe4ac', 'M6 3h9v11H6z') + path('#bf5544','M8 5h5v1H8zM8 7h5v1h-2v1h2v3h-2v1h-1v-3H9v2H8V9h2V8H8z'),
    mines: path('#ffcd69','M11 0h1v2h-1zM14 2h2v1h-2zM13 0h1v1h-1zM13 4h1v1h-1z') + path('#b5c6ed','M4 4h3V2h3v1h2v1H9v2h2v1h2v6h-2v2H3v-1H1V7h2V5h1z') + path('#505e93','M3 6h6v1h2v2h1v3h-2v2H4v-1H2V8h1z') + path(milk,'M4 7h3v1H5v2H4z') + path(pink, 'M8 7h1v1H8zM7 8h1v1H7zM6 9h1v1H6zM8 9h1v1H8z'),
    ice: path('#89dff4','M5 1h6v1h2v4h1v2h1v4h-3v2H4v-2H1V8h1V6h1V2h2z') + path('#31447b','M5 2h6v1h1v4h1v6H3V7h1V3h1z') + path('#f2faff','M5 4h2v1h2V4h2v2h1v7H4V6h1z') + path(ink,'M5 6h1v2H5zM10 6h1v2h-1z') + path('#ffb241','M7 7h2v2H7zM3 13h4v2H3zM9 13h4v2H9z'),
    duel: path('#e998a9','M1 1h3v1h1v1h1v1h1v1h1v1h1v1h1v1h1v1h1v1h1v2h-3v-1H9v-1H8V9H7V8H6V7H5V6H4V5H3V4H1z') + path('#d9ebff','M12 1h3v3h-2v1h-1v1h-1v1h-1v1H9v1H8v1H7v1H6v1H3v-2h1V9h1V8h1V7h1V6h1V5h1V4h1V3h1V2h1z') + path(gold,'M1 8h2v2h2v2h2v2H5v-1H3v-2H1zM13 8h2v3h-2v2h-2v1H9v-2h2v-2h2zM1 13h2v2H1zM13 13h2v2h-2z'),
    pasture: path(milk,'M5 1h6v1h2v2h2v6h-2v2h-2v2H5v-2H3v-2H1V4h2V2h2z') + path('#705970','M0 6h3v2H0zM13 6h3v2h-3zM5 6h6v1h1v5h-2v3H6v-3H4V7h1z') + path(milk,'M5 8h2v2H5zM9 8h2v2H9z') + path(pink,'M7 12h2v1H7z'),
    home: path('#594753','M2 7h12v7H2zM4 5h8v3H4z') + path('#ffe3a4','M2 6h12v2H2zM3 8h3v5H3zM10 8h3v5h-3z') + path('currentColor','M7 1h6v3H8v2H7z'),
    trap: path('#986b45','M2 4h2v5h1v2h6V9h1V4h2v6h-2v3H4v-3H2zM5 6h2v3H5zM9 6h2v3H9zM7 4h2v2H7z'),
    back: path('currentColor','M7 2h3v2H8v2H6v1h9v2H6v1h2v2h2v2H7v-2H5v-2H3V8H1V7h2V6h2V4h2z'),
    reset: path('currentColor','M3 1h2v2h6v1h2v2h1v5h-2v2h-2v1H5v-1H3v-2H2V9h2v2h2v1h4v-1h2V6h-2V5H5v2H1V3h2z'),
    undo: path('currentColor','M6 2h2v2H6v1h6v1h2v2h1v4h-2v2h-3v-2h2v-2h1V8h-2V7H6v1h2v2H6V9H4V8H3V7H1V5h2V4h1V3h2z'),
    book: path('currentColor','M0 2h6v1h4V2h6v11h-6v1H6v-1H0zm2 2v7h4v1h1V5H6V4zm12 0h-4v1H9v7h1v-1h4z'),
    play: path('currentColor','M4 2h2v1h2v2h2v1h2v1h2v2h-2v1h-2v1H8v2H6v1H4z'),
    close: path('currentColor', 'M2 2h3v2h2v2h2V4h2V2h3v3h-2v2h-2v2h2v2h2v3h-3v-2H9v-2H7v2H5v2H2v-3h2V9h2V7H4V5H2z')
  };
  return name => `<svg viewBox="0 0 16 16" class="icon" aria-hidden="true">${animals[name] || icons[name]}</svg>`;
})();
