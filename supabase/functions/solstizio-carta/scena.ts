// La scena del giorno per le carte di Solstizio: luogo di Bologna, ora, meteo, luna,
// stagione, feste, dettaglio a sorpresa. Funzioni pure: stesso giorno e stesso meteo =
// stesso testo. ⚠️ La cornice la disegna l'IA (la fa comunque, anche vietandola), ma SENZA
// targhetta: dentro ci scriverebbe numeri a caso. La targhetta coi giorni la mette l'app.

export type Meteo = { codice: number | null; min: number | null; max: number | null; media: number | null; nuvole: number | null; neve: number | null };
export type Scena = { luogo: string; didascalia: string; prompt: string; corto: string; seme: number };
type Luogo = { nome: string; en: string; interno?: boolean };

export const LUOGHI: Luogo[] = [
  { nome: 'Le Due Torri', en: 'the two medieval brick towers of Bologna rising above red terracotta rooftops: the Asinelli tower, extremely tall, very slender and square, almost needle-like, perfectly upright, with a small battlemented top; right beside it the Garisenda tower, half as tall, plain and square with a flat top, leaning only very slightly to one side' },
  { nome: 'San Luca', en: 'the Sanctuary of the Madonna di San Luca on top of its hill: a round terracotta-pink baroque basilica with one large dome, and a long covered arcade of porticoes climbing the slope' },
  { nome: 'Il Nettuno', en: 'the Fountain of Neptune in Bologna: a dark bronze statue of Neptune holding a trident on a carved marble pedestal with a wide basin, in front of a crenellated medieval red brick palace' },
  { nome: 'Il canale di via Piella', en: 'the hidden canal of via Piella in Bologna: a narrow water canal between tall ochre, red and yellow old houses with shutters and small balconies, with reflections' },
  { nome: 'Piazza Maggiore', en: 'Piazza Maggiore in Bologna: a wide medieval square with the huge basilica of San Petronio, whose facade is white and pink marble in the lower half and rough unfinished brown brick in the upper half' },
  { nome: 'Le Sette Chiese', en: 'the Santo Stefano complex in Bologna: a cobbled triangular square with a cluster of small medieval brick Romanesque churches, one of them octagonal, and elegant porticoed palaces' },
  { nome: "Il cortile dell'Archiginnasio", en: 'the courtyard of the Archiginnasio in Bologna: a two-storey renaissance arcaded courtyard with slender columns, ochre walls covered with colourful painted heraldic shields without writing, a stone well' },
  { nome: 'I Giardini Margherita', en: 'the pond of the Giardini Margherita park in Bologna, with a small rocky island, old trees along the shore, a curved path and an iron bench' },
  { nome: 'La scalinata del Pincio', en: 'the monumental 19th century white stone staircase of the Montagnola park in Bologna, with balustrades, street lamps and a sculpted fountain at its foot' },
  { nome: 'Il portico dei Servi', en: 'the portico of Santa Maria dei Servi in Bologna: a wide airy quadriportico with very slender marble columns and light round arches around an open square' },
  { nome: 'San Michele in Bosco', en: 'the panoramic terrace of San Michele in Bosco in Bologna: a white renaissance church on a wooded hill, overlooking the red rooftops and medieval towers of the city below' },
  { nome: 'Villa Spada', en: 'the Italian terraced garden of Villa Spada in Bologna, with clipped box hedges, terracotta statues, a staircase and wooded hills behind' },
  { nome: 'Il Quadrilatero', en: 'a narrow medieval market alley of the Quadrilatero in Bologna, with colourful awnings, crates of fruit, flowers and fish stalls, no signs, old terracotta houses' },
  { nome: 'Il portico di San Luca', en: 'the arch of the Meloncello in Bologna, a curved baroque terracotta archway where the long hillside portico begins to climb' },
  { nome: 'I tetti rossi', en: 'the endless sea of red terracotta rooftops of Bologna seen from above, with chimneys, small roof terraces, medieval towers and church domes' },
  { nome: 'Corte Isolani', en: 'the medieval Casa Isolani in Bologna with its very tall ancient wooden oak beams holding up the upper floor over the street portico' },
  { nome: 'San Domenico', en: 'the San Domenico square in Bologna, cobbled, with a brick gothic church, a tall column with a statue, and medieval raised stone tombs on small columns' },
  { nome: 'Porta Saragozza', en: 'Porta Saragozza in Bologna, a neo-medieval crenellated red brick city gate with two round towers and arcades on each side' },
  { nome: 'Piazza Santo Stefano di sera', en: 'an elegant porticoed square in Bologna with terracotta palaces, arched windows, cobblestones and wrought-iron street lamps' },
  { nome: 'La finestra sui colli', en: 'a view of the gentle hills south of Bologna with vineyards, cypresses and an old farmhouse, the towers of the city small in the distance' },
  { nome: 'Il voltone del Podestà', en: 'the Palazzo del Podestà in Bologna: a long renaissance palace with arches and half columns of golden stone, topped by a square brick bell tower' },
  { nome: 'La Certosa', en: 'the peaceful monumental cloister of the Certosa in Bologna, with arcades, cypresses, ivy and marble angels' },
  { nome: 'Strada Maggiore', en: 'the portico of Strada Maggiore in Bologna, seen from inside: a long row of tall terracotta arches with wooden beams, terrazzo floor, one of the Two Towers at the end of the street' },
  { nome: 'Il parco di Villa Ghigi', en: 'the meadows of the Villa Ghigi park on the hills of Bologna, with old fruit trees, a large cedar and the red city with its towers in the valley' },
  { nome: 'San Francesco', en: 'the apse of the San Francesco church in Bologna with its gothic flying buttresses, two brick bell towers and small medieval pyramid-roofed tombs on columns' },
  { nome: 'Il giardino di San Leonardo', en: 'a secret inner garden of an old palace in Bologna, with a pergola, a stone fountain, terracotta pots and a loggia with arches' },
  { nome: 'La Montagnola', en: 'the round fountain of the Montagnola park in Bologna, with stone lions and sea creatures, surrounded by tall plane trees' },
  { nome: 'Il Navile', en: 'the old Navile canal of Bologna, with a brick lock, a stone bridge, willows and a small wooden boat' },
  { nome: 'Lo studiolo del liutaio', en: 'the warm workshop of a violin maker in Bologna, seen through a large window under a portico: violins hanging, wood shavings, a lamp' },
  { nome: "L'osteria sotto i portici", en: 'a cosy old osteria under a portico in Bologna, wooden tables, copper pots, warm lamps, no signs' },
];

const DETTAGLI: [string, string][] = [
  ['una volpe', 'a small fox'], ['un gufo', 'an owl'], ['un gatto nero', 'a black cat'], ['una lanterna', 'a glowing brass lantern left on the ground'],
  ['una bicicletta', 'an old bicycle leaning on a wall'], ['una rondine di carta', 'a paper bird in flight'], ['un pettirosso', 'a robin'],
  ['un ombrello rosso', 'an open red umbrella left on the ground'], ['un violino', 'a violin resting on a bench'], ['una lepre', 'a hare'],
  ['una civetta', 'a little owl'], ['una mongolfiera', 'a small striped hot air balloon far in the sky'], ['un riccio', 'a hedgehog'],
  ['un libro aperto', 'an open book on a stone step'], ['un cane che dorme', 'a sleeping dog'], ['una falena dorata', 'a golden moth'],
  ['una chiave', 'an ornate golden key on the ground'], ['due colombe', 'two doves'],
];

/** La natura e i colori, a tappe di circa due settimane: la carta deve sapere a che punto è l'anno. */
const NATURA: [string, string][] = [ // [fino a MM-DD compreso, descrizione]
  ['01-20', 'deep winter, bare branches, hoarfrost and holly; palette of midnight teal, ivory and antique gold'],
  ['02-08', 'late winter, bare branches with tiny closed buds, snowdrops; palette of steel blue, ivory and pale gold'],
  ['02-25', 'end of winter, yellow mimosa and first hazel catkins; palette of grey-blue, mimosa yellow and ivory'],
  ['03-20', 'the threshold of spring, almond trees beginning to blossom, violets and primroses; palette of soft teal, pale pink and gold'],
  ['04-10', 'early spring, cherry and magnolia blossom, first tender leaves; palette of pale pink, sage green and gold'],
  ['05-05', 'full spring, wisteria in bloom, fresh bright leaves; palette of lilac, fresh green and gold'],
  ['06-05', 'late spring, climbing roses and poppies; palette of rose, leaf green and warm ivory'],
  ['06-30', 'early summer, linden trees, fireflies and jasmine; palette of turquoise, green and gold'],
  ['08-05', 'high summer, sunflowers, oleander, golden wheat; palette of turquoise, coral and gold'],
  ['09-05', 'late summer, dry grass, figs and long golden light; palette of ochre, turquoise and terracotta'],
  ['10-05', 'early autumn, ripe grapes, first yellow leaves; palette of amber, olive green and burgundy'],
  ['11-05', 'full autumn, blazing red and gold leaves, pumpkins and chestnuts; palette of burgundy, orange and deep green'],
  ['12-01', 'late autumn, last leaves falling, persimmons on bare trees; palette of russet, slate and old gold'],
  ['12-31', 'early winter, bare branches, pine cones, red berries; palette of deep teal, burgundy and gold'],
];

const g = (iso: string) => Math.floor(Date.parse(iso + 'T00:00:00Z') / 86400000);
const iso = (n: number) => new Date(n * 86400000).toISOString().slice(0, 10);

/** Sequenza pseudocasuale fissa (mulberry32). */
function caso(seme: number) {
  let a = seme >>> 0;
  return () => { a = (a + 0x6d2b79f5) | 0; let t = Math.imul(a ^ (a >>> 15), 1 | a); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
}

/** I luoghi girano tutti prima di tornare: ogni giro è mescolato a modo suo, e nella sua prima
 *  metà ci va solo chi stava nella prima metà del giro di prima — così un luogo non torna mai
 *  prima di mezzo giro (feste a parte). */
function mescola(v: number[], r: () => number): number[] {
  for (let i = v.length - 1; i > 0; i--) { const j = Math.floor(r() * (i + 1)); [v[i], v[j]] = [v[j], v[i]]; }
  return v;
}
export function luogoDi(giorno: string): Luogo {
  const n = LUOGHI.length, meta = n / 2, k = Math.max(0, g(giorno) - g('2027-01-01'));
  let v = mescola(LUOGHI.map((_, i) => i), caso(20270));
  for (let giro = 1; giro <= Math.floor(k / n); giro++) {
    const r = caso(20270 + giro);
    v = [...mescola(v.slice(0, meta), r), ...mescola(v.slice(meta), r)];
  }
  return LUOGHI[v[k % n]];
}

export function pasqua(a: number): string {
  const b = a % 19, c = Math.floor(a / 100), d = a % 100, e = Math.floor(c / 4), f = c % 4, h = Math.floor((c + 8) / 25);
  const i = Math.floor((c - h + 1) / 3), k = (19 * b + c - e - i + 15) % 30, l = Math.floor(d / 4), m = d % 4;
  const o = (32 + 2 * f + 2 * l - k - m) % 7, p = Math.floor((b + 11 * k + 22 * o) / 451), q = k + o - 7 * p + 114;
  return `${a}-${String(Math.floor(q / 31)).padStart(2, '0')}-${String((q % 31) + 1).padStart(2, '0')}`;
}

// Equinozi e solstizi: Meeus cap. 27, gli stessi numeri di Astro.kt (giorno italiano).
const BASE = [[2451623.80984, 365242.37404, 0.05169, -0.00411, -0.00057], [2451716.56767, 365241.62603, 0.00325, 0.00888, -0.0003],
  [2451810.21715, 365242.01767, -0.11575, 0.00337, 0.00078], [2451900.05952, 365242.74049, -0.06223, -0.00823, 0.00032]];
const TERMINI = [[485, 324.96, 1934.136], [203, 337.23, 32964.467], [199, 342.08, 20.186], [182, 27.85, 445267.112], [156, 73.14, 45036.886],
  [136, 171.52, 22518.443], [77, 222.54, 65928.934], [74, 296.72, 3034.906], [70, 243.58, 9037.513], [58, 119.81, 33718.147], [52, 297.17, 150.678],
  [50, 21.02, 2281.226], [45, 247.54, 29929.562], [44, 325.15, 31555.956], [29, 60.93, 4443.417], [18, 155.12, 67555.328], [17, 288.79, 4562.452],
  [16, 198.04, 62894.029], [14, 199.76, 31436.921], [12, 95.39, 14577.848], [12, 287.11, 31931.756], [12, 320.81, 34777.259], [9, 227.73, 1222.114], [8, 15.45, 16859.074]];
export const giornoRoma = (d: Date) => new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Rome' }).format(d);
export function evento(anno: number, i: number): string {
  const y = (anno - 2000) / 1000, c = BASE[i], j0 = c[0] + y * (c[1] + y * (c[2] + y * (c[3] + y * c[4])));
  const t = (j0 - 2451545) / 36525, R = Math.PI / 180, w = (35999.373 * t - 2.47) * R;
  const s = TERMINI.reduce((x, r) => x + r[0] * Math.cos((r[1] + r[2] * t) * R), 0);
  const jde = j0 + (0.00001 * s) / (1 + 0.0334 * Math.cos(w) + 0.0007 * Math.cos(2 * w));
  return giornoRoma(new Date((jde - 2440587.5) * 86400000 - 69000));
}

/** La stagione astronomica: 0 primavera, 1 estate, 2 autunno, 3 inverno (il giorno dell'evento è già la nuova). */
export function stagione(giorno: string): number {
  const a = Number(giorno.slice(0, 4));
  for (let i = 3; i >= 0; i--) if (giorno >= evento(a, i)) return i;
  return 3;
}
const CORNICI = [
  'sage green enamel and antique gold whiplash lines, with cherry blossom and violets in the corners',
  'turquoise enamel and antique gold whiplash lines, with sunflowers and wheat ears in the corners',
  'burgundy enamel and antique gold whiplash lines, with vine leaves and grapes in the corners',
  'deep night blue enamel and antique gold whiplash lines, with holly leaves and pine cones in the corners',
];

type Festa = { nome: string; en: string; luogo?: string; ora?: Ora; cielo?: boolean };
type Ora = 'alba' | 'giorno' | 'tramonto' | 'notte';
export function festa(giorno: string): Festa | null {
  const a = Number(giorno.slice(0, 4)), md = giorno.slice(5), P = g(pasqua(a));
  const fisse: Record<string, Festa> = {
    '01-01': { nome: 'Capodanno', en: 'New Year celebration, golden and silver fireworks bursting in the sky', luogo: 'Piazza Maggiore', ora: 'notte' },
    '01-06': { nome: 'la Befana', en: 'Epiphany night, the kind old Befana witch flying on a broomstick across the sky with a sack of gifts', luogo: 'I tetti rossi', ora: 'notte' },
    '02-14': { nome: 'San Valentino', en: 'Valentine day, two swans and a trail of red roses', luogo: 'I Giardini Margherita', ora: 'tramonto' },
    '03-08': { nome: 'la festa della donna', en: 'huge bunches of yellow mimosa everywhere' },
    '04-25': { nome: 'la Liberazione', en: 'red poppies and green, white and red ribbons in the wind', luogo: 'Il Nettuno' },
    '05-01': { nome: 'il Primo maggio', en: 'spring picnic with red carnations', luogo: 'Il parco di Villa Ghigi', ora: 'giorno' },
    '06-02': { nome: 'la Repubblica', en: 'green, white and red festoons in the wind', luogo: 'Il voltone del Podestà', ora: 'giorno' },
    '08-10': { nome: 'San Lorenzo', en: 'the night of the falling stars, dozens of golden shooting stars', luogo: 'La finestra sui colli', ora: 'notte' },
    '08-15': { nome: 'Ferragosto', en: 'midsummer feast, watermelon slices and paper lanterns', luogo: 'San Michele in Bosco', ora: 'tramonto' },
    '10-04': { nome: 'San Petronio', en: 'the feast of the patron saint of Bologna, golden festoons and garlands of vine leaves', luogo: 'Piazza Maggiore', ora: 'tramonto' },
    '10-31': { nome: 'la notte delle zucche', en: 'glowing carved pumpkins and bats, gentle fairy-tale mood', luogo: 'Corte Isolani', ora: 'notte' },
    '11-01': { nome: 'Ognissanti', en: 'chrysanthemums and many small candle lights', luogo: 'La Certosa', ora: 'tramonto' },
    '12-08': { nome: "l'Immacolata", en: 'a tall Christmas tree with golden lights', luogo: 'Il portico dei Servi', ora: 'notte' },
    '12-13': { nome: 'Santa Lucia', en: 'Christmas market with candles and lanterns', luogo: 'Il portico dei Servi', ora: 'notte' },
    '12-24': { nome: 'la Vigilia', en: 'Christmas Eve, warm lit windows and one very bright comet star', luogo: 'Le Sette Chiese', ora: 'notte' },
    '12-25': { nome: 'Natale', en: 'Christmas day, a great decorated Christmas tree with golden lights', luogo: 'Piazza Maggiore', ora: 'notte' },
    '12-31': { nome: 'San Silvestro', en: 'New Year eve, golden fireworks and lanterns', luogo: 'Le Due Torri', ora: 'notte' },
  };
  const n = g(giorno);
  if (n === P) return { nome: 'Pasqua', en: 'Easter morning, painted eggs, a white hare and garlands of spring flowers', luogo: 'San Luca', ora: 'alba' };
  if (n === P + 1) return { nome: 'Pasquetta', en: 'spring picnic on a meadow with a wicker basket and kites in the sky', luogo: 'Il parco di Villa Ghigi', ora: 'giorno' };
  if (n === P - 47) return { nome: 'Martedì grasso', en: 'Carnival, swirling confetti, paper streamers and Venetian masks', luogo: 'Piazza Maggiore' };
  const E: Festa[] = [
    { nome: "l'equinozio di primavera", en: 'the spring equinox, sky split in two equal halves, golden sun on the left and silver moon with stars on the right, an explosion of blossom', luogo: 'San Luca', ora: 'alba' },
    { nome: "il solstizio d'estate", en: 'the summer solstice, one enormous triumphant golden sun with a decorated radiant halo filling the sky', luogo: 'San Luca', ora: 'giorno' },
    { nome: "l'equinozio d'autunno", en: 'the autumn equinox, sky split in two equal halves, golden sun on the left and silver moon with stars on the right, whirling red leaves', luogo: 'Le Due Torri', ora: 'tramonto' },
    { nome: "il solstizio d'inverno", en: 'the winter solstice, the longest night, a huge silver moon with a decorated halo and giant golden snow crystals', luogo: 'Le Due Torri', ora: 'notte', cielo: true },
  ];
  for (let i = 0; i < 4; i++) if (evento(a, i) === giorno) return E[i];
  return fisse[md] ?? null;
}

/** Fase della luna: età in giorni dalla luna nuova del 6 gennaio 2000 (18:14 UTC), alla sera. */
export function luna(giorno: string): { nome: string; en: string } {
  const eta = (((Date.parse(giorno + 'T20:00:00Z') - Date.UTC(2000, 0, 6, 18, 14)) / 86400000) % 29.530588 + 29.530588) % 29.530588;
  if (eta < 1.5 || eta > 28) return { nome: 'luna nuova', en: 'no moon at all, a sky full of bright stars' };
  if (eta < 6.4) return { nome: 'falce crescente', en: 'a thin crescent moon lit on its right side' };
  if (eta < 8.4) return { nome: 'primo quarto', en: 'a half moon lit on its right side' };
  if (eta < 13.3) return { nome: 'luna crescente', en: 'an almost full moon' };
  if (eta < 16.3) return { nome: 'luna piena', en: 'a large round full moon' };
  if (eta < 21.1) return { nome: 'luna calante', en: 'a slightly waning, almost full moon' };
  if (eta < 23.1) return { nome: 'ultimo quarto', en: 'a half moon lit on its left side' };
  return { nome: 'falce calante', en: 'a thin crescent moon lit on its left side' };
}

/** Il codice WMO di Open-Meteo → [italiano, inglese, cielo coperto?]. */
export function tempo(m: Meteo): [string, string, boolean] {
  const c = m.codice;
  if (c == null) return ['', '', false];
  if ((m.neve ?? 0) >= 0.5 || (c >= 71 && c <= 77) || c === 85 || c === 86) return ['neve', 'snow falling in large flakes, snow covering roofs and ground', true];
  if (c === 45 || c === 48) return ['nebbia', 'thick soft fog wrapping everything, shapes fading into the distance', true];
  if (c >= 95) return ['temporale', 'dramatic thunderstorm, one elegant golden lightning, dark swirling clouds, rain', true];
  if (c === 56 || c === 57 || c === 66 || c === 67) return ['pioggia gelata', 'freezing rain, glittering icicles, wet reflections', true];
  if (c >= 51 && c <= 57) return ['pioggerella', 'light drizzle, glossy wet stone with reflections, pale clouds', true];
  if (c >= 61) return ['pioggia', 'steady rain in fine lines, puddles with reflections, grey stylised clouds', true];
  if (c === 3) return ['cielo coperto', 'overcast sky with large stylised swirling clouds', true];
  if (c === 2) return ['qualche nuvola', 'a few stylised curling clouds', false];
  return ['sereno', 'perfectly clear sky', false];
}

export function scena(giorno: string, m: Meteo): Scena {
  const seme = g(giorno), r = caso(seme), f = festa(giorno), l = luna(giorno);
  const luogo = f?.luogo ? LUOGHI.find((x) => x.nome === f.luogo)! : luogoDi(giorno);
  const ora: Ora = f?.ora ?? (['alba', 'giorno', 'tramonto', 'notte', 'giorno', 'notte'] as Ora[])[Math.floor(r() * 6)];
  const [tIt, tEn, coperto] = tempo(m);
  const luce: Record<Ora, string> = {
    alba: coperto ? 'early morning, soft pearly light' : 'dawn, low rising sun with a decorative radiant halo',
    giorno: coperto ? 'daytime, diffused light, no sun visible' : 'midday, sun with a decorative radiant halo',
    tramonto: coperto ? 'dusk, warm lit windows and lamps' : 'sunset, large low sun with a decorative radiant halo, warm lit windows',
    notte: f?.cielo ? 'night, deep starry sky, warm lit windows' : coperto ? 'night, deep dark sky without moon, warm lit windows and lamps' : `night, ${l.en}${l.nome === 'luna nuova' ? '' : ' with a decorative halo and stars'}, warm lit windows`,
  };
  const oraIt: Record<Ora, string> = { alba: "all'alba", giorno: 'di giorno', tramonto: 'al tramonto', notte: 'di notte' };
  const md = giorno.slice(5), natura = NATURA.find(([fino]) => md <= fino)![1];
  const [dIt, dEn] = DETTAGLI[Math.floor(r() * DETTAGLI.length)];
  // Senza dirlo, d'inverno il modello mette la neve anche col sereno.
  const senzaNeve = tEn && tIt !== 'neve' && /^(0[123]|1[12])/.test(md) ? ' The ground and roofs are bare and dry of snow.' : '';
  const freddo = m.min != null && m.min <= 0 && tIt !== 'neve' ? ' Frost glittering on every surface.' : '';
  const caldo = m.max != null && m.max >= 33 ? ' Shimmering summer heat.' : '';
  const cornice = CORNICI[stagione(giorno)];
  const prompt = `Art Nouveau decorative poster illustration, Paris 1900, bold elegant contour lines, flowing whiplash curves, flat harmonious colours with antique gold accents, rich detail. The scene sits inside a slim ornate border of ${cornice}, which touches the edges of the image. ` +
    `Subject: ${luogo.en}. ` + (f ? `Occasion: ${f.en}. ` : '') + `Time: ${luce[ora]}. ` + (tEn ? `Weather: ${tEn}. ` : '') + senzaNeve + freddo + caldo +
    ` Season: ${natura}. ` + (f ? '' : `One small surprise detail: ${dEn}. `) +
    `Vertical composition, the main building centred in the middle of the picture, sky above, quiet foreground at the bottom. The border has no plaque and no label. No people in the foreground. No text, no letters, no numbers, no signs, no signature.`;
  // Per Alibaba, che legge circa 800 caratteri e taglia il resto: le stesse cose in meno parole, e
  // dette in positivo — il suo modello tende a disegnare quel che gli si chiede di non disegnare.
  const naturaCorta = senzaNeve ? natura.replace(/hoarfrost( and |, )?/, '') : natura;
  // In coda sta quel che si può perdere: cornice per intero, stagione e dettaglio.
  const corto = [`Art Nouveau poster illustration, bold contour lines, whiplash curves, flat harmonious colours, antique gold. Vertical, main building centred, quiet empty foreground, slim ornate border touching the image edges`,
    `Subject: ${luogo.en}`, f && `Occasion: ${f.en}`, `Time: ${luce[ora]}`, tEn && `Weather: ${tEn}`,
    senzaNeve && 'Bare dry grey stone ground, clean dark roofs', freddo.trim().replace(/\.$/, ''), caldo.trim().replace(/\.$/, ''),
    `Border: ${cornice}`, `Season: ${naturaCorta}`, !f && `Small detail: ${dEn}`].filter(Boolean).join('. ') + '.';
  const did = [f ? f.nome[0].toUpperCase() + f.nome.slice(1) : null, oraIt[ora], tIt || null, ora === 'notte' && !coperto ? l.nome : null, f ? null : `con ${dIt}`].filter(Boolean).join(' · ');
  return { luogo: luogo.nome, didascalia: did[0].toUpperCase() + did.slice(1), prompt, corto, seme };
}
export { g as numeroGiorno, iso as isoDi };
