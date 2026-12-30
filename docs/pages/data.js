/* Christmas Wonderland (合成圣诞树) — Canonical 37 Elements, 56 Recipes, 6 Wonderland Milestones & Demo Choreography
   100% synced with app/src/main/assets/data/christmas_recipes.json, ChristmasHintEngine.kt & DemoDirector.kt */
(function (global) {
  'use strict';

  const BASE_IDS = ['snow', 'pine', 'flame', 'starlight'];

  const CATEGORIES = [
    { id: 'all', zh: '全部', en: 'All' },
    { id: 'BASIC', zh: '基础元素', en: 'Primordial' },
    { id: 'MATERIAL', zh: '炼金素材', en: 'Materials' },
    { id: 'TABLE_GIFT', zh: '桌面摆件', en: 'Tabletop' },
    { id: 'CREATURE', zh: '地面生灵', en: 'Creatures' },
    { id: 'LANDMARK_WALL', zh: '地标与墙饰', en: 'Landmarks & Wall' },
    { id: 'WONDERLAND', zh: '全屋天象', en: 'Atmosphere' }
  ];

  const ROLE_LABELS = {
    INGREDIENT: { zh: '炼金原料 · 星环', en: 'Alchemical Orb · Ring' },
    TABLE_PROP: { zh: '桌面摆件 · 落位电视柜', en: 'Tabletop Prop · Console' },
    FLOOR_CREATURE: { zh: '地面生灵 · 地板巡游可抛飞', en: 'Floor Creature · Tossable' },
    FLOOR_LANDMARK: { zh: '客厅地标 · 房间双翼', en: 'Room Landmark · Wing' },
    WALL_DECOR: { zh: '墙面挂饰 · 贴墙磁吸', en: 'Wall Decor · Snap' },
    ROOM_ATMOSPHERE: { zh: '全屋天象 · 空间笼罩', en: 'Room Atmosphere · Dome' }
  };

  const ELEMENTS = [
    // 1-4: Basic
    {
      index: 1, id: 'snow', nameZh: '冰雪', nameEn: 'Snow',
      category: 'BASIC', spatialRole: 'INGREDIENT', isBasic: true,
      primaryColor: '#5BA9E6', accentColor: '#DFF4FF',
      summaryZh: '掌心的一片初雪，轻轻一碰就结出六角冰花。',
      summaryEn: 'A first flake in your palm, crystallizing at a gentle touch into a six-pointed prism.'
    },
    {
      index: 2, id: 'pine', nameZh: '松木', nameEn: 'Pine',
      category: 'BASIC', spatialRole: 'INGREDIENT', isBasic: true,
      primaryColor: '#2E8F60', accentColor: '#A9DF8A',
      summaryZh: '揉开一小束松针，冬天的森林就有了香气。',
      summaryEn: 'Crush a sprig of needles and the scent of a winter forest fills the room.'
    },
    {
      index: 3, id: 'flame', nameZh: '暖火', nameEn: 'Warm Flame',
      category: 'BASIC', spatialRole: 'INGREDIENT', isBasic: true,
      primaryColor: '#DF6432', accentColor: '#FFD67A',
      summaryZh: '取自壁炉的一簇小火，能把寒夜烤得暖融融。',
      summaryEn: 'A bright hearth ember that warms even the frostiest December midnight.'
    },
    {
      index: 4, id: 'starlight', nameZh: '星光', nameEn: 'Starlight',
      category: 'BASIC', spatialRole: 'INGREDIENT', isBasic: true,
      primaryColor: '#D9A136', accentColor: '#FFF0B8',
      summaryZh: '从夜空摘下的小星星，照亮藏在枝叶里的秘密。',
      summaryEn: 'A plucked star lighting quiet secrets tucked deep among spruce boughs.'
    },

    // 5-11: Materials
    {
      index: 5, id: 'magic_dust', nameZh: '圣诞魔尘', nameEn: 'Magic Dust',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#A87CE6', accentColor: '#FFE596',
      summaryZh: '两颗星星相碰，落下一捧会让玩偶醒来的金粉。',
      summaryEn: 'Two stars collide into golden dust capable of waking holiday dolls to life.'
    },
    {
      index: 6, id: 'ice_crystal', nameZh: '冰晶雪花', nameEn: 'Ice Crystal',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#56CCE8', accentColor: '#CFE2FF',
      summaryZh: '星光穿过雪片，冻成一枚透明的小棱镜。',
      summaryEn: 'Starlight passing through snow freezes into a translucent pocket prism.'
    },
    {
      index: 7, id: 'bell', nameZh: '金色铃铛', nameEn: 'Golden Bell',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#E09E2A', accentColor: '#FFECA8',
      summaryZh: '摇一摇，清脆的铃声能传到很远的雪地。',
      summaryEn: 'Give it a gentle shake and its crisp chime carries far across snowfields.'
    },
    {
      index: 8, id: 'sugar', nameZh: '冬日糖霜', nameEn: 'Frosting Sugar',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#E8BFC6', accentColor: '#FFF9D6',
      summaryZh: '从热可可里结出的糖粒，像雪一样细。',
      summaryEn: 'Fine crystalline sugar drawn from steaming cocoa, delicate as fresh snow.'
    },
    {
      index: 9, id: 'gingerbread', nameZh: '香烤姜饼', nameEn: 'Gingerbread',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#C57636', accentColor: '#FBE0A8',
      summaryZh: '刚出炉的姜饼，边缘还冒着肉桂香。',
      summaryEn: 'Warm from the hearth oven, crisp edges wafting sweet cinnamon spice.'
    },
    {
      index: 10, id: 'ribbon', nameZh: '红金丝带', nameEn: 'Festive Ribbon',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#CC3446', accentColor: '#FFD16B',
      summaryZh: '魔尘在火光里抽成金丝，织进一条红缎带。',
      summaryEn: 'Magic dust spun by firelight into golden thread woven through crimson silk.'
    },
    {
      index: 11, id: 'frost', nameZh: '晶莹冬霜', nameEn: 'Winter Frost',
      category: 'MATERIAL', spatialRole: 'INGREDIENT', isBasic: false,
      primaryColor: '#6EA3E6', accentColor: '#D8F8FF',
      summaryZh: '一层薄霜沿着冰晶生长，悄悄描出冬日的轮廓。',
      summaryEn: 'Gossamer frost creeping along ice crystals, quietly tracing winter edges.'
    },

    // 12-18 + 37: Table Gifts
    {
      index: 12, id: 'cocoa', nameZh: '热可可', nameEn: 'Hot Cocoa',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#B34334', accentColor: '#FFE0BA',
      summaryZh: '桌上多了一杯热可可，棉花糖正在慢慢融化。',
      summaryEn: 'A steaming mug settles onto your console as marshmallows gently melt.'
    },
    {
      index: 13, id: 'candle', nameZh: '圣诞暖烛', nameEn: 'Festive Candle',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#E58D35', accentColor: '#FFF1AE',
      summaryZh: '松香蜡烛亮起来，烛影在桌边轻轻摇晃。',
      summaryEn: 'A pine-scented taper flickers, casting soft golden waves along the table.'
    },
    {
      index: 14, id: 'gift_box', nameZh: '圣诞礼盒', nameEn: 'Gift Box',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#D13044', accentColor: '#FFE082',
      summaryZh: '红纸金带包起一颗星，等你轻拍盒盖。',
      summaryEn: 'Crimson paper and gold ribbon wrapping a star, waiting for a gentle tap.'
    },
    {
      index: 15, id: 'candy_cane', nameZh: '拐杖糖罐', nameEn: 'Candy Cane Jar',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#E54457', accentColor: '#E9FFFA',
      summaryZh: '一把红白相间的薄荷糖，弯弯地探出罐口。',
      summaryEn: 'Striped peppermint canes peeking playfully over a glass apothecary jar.'
    },
    {
      index: 16, id: 'snow_globe', nameZh: '雪景水晶球', nameEn: 'Snow Globe',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#4BAED4', accentColor: '#FFF1D2',
      summaryZh: '圆圆的玻璃罩里，藏着一座下雪的小村庄。',
      summaryEn: 'Inside a blown-glass dome rests a tiny snowbound alpine village.'
    },
    {
      index: 17, id: 'gingerbread_house', nameZh: '暖光姜饼屋', nameEn: 'Gingerbread House',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#B86435', accentColor: '#FAD498',
      summaryZh: '两片姜饼搭起小屋，糖霜屋檐下透出灯光。',
      summaryEn: 'Two spiced walls raise a frosted cottage glowing warmly from within.'
    },
    {
      index: 18, id: 'music_box', nameZh: '圣诞八音盒', nameEn: 'Music Box',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#D4903A', accentColor: '#B54748',
      summaryZh: '星光落在齿轮上，小小的旋转木马奏起冬日小调。',
      summaryEn: 'Starlight turns tiny brass gears as a miniature carousel plays a winter waltz.'
    },

    // 19-24: Floor Creatures
    {
      index: 19, id: 'snowman', nameZh: '蹦跳雪人', nameEn: 'Bouncy Snowman',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#86CBEB', accentColor: '#E0424A',
      summaryZh: '两团雪叠在一起，戴上围巾就开始蹦跳。',
      summaryEn: 'Two stacked snowballs tie on a crimson scarf and hop cheerfully across the rug.'
    },
    {
      index: 20, id: 'penguin', nameZh: '围巾企鹅', nameEn: 'Scarf Penguin',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#4E8FC7', accentColor: '#FFB054',
      summaryZh: '小企鹅踩着碎步，在客厅里找最凉快的地方。',
      summaryEn: 'Waddling in brisk steps, occasionally belly-sliding across your living room.'
    },
    {
      index: 21, id: 'reindeer', nameZh: '红鼻驯鹿', nameEn: 'Red-Nosed Reindeer',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#B57239', accentColor: '#F54F42',
      summaryZh: '循着铃声跑来的驯鹿，鼻尖亮得像小灯。',
      summaryEn: 'Drawn indoors by golden bells, its crimson nose gleaming like a lantern.'
    },
    {
      index: 22, id: 'arctic_fox', nameZh: '星尾雪狐', nameEn: 'Arctic Fox',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#88BCEB', accentColor: '#EBD9FF',
      summaryZh: '小雪狐轻轻掠过地板，尾巴上沾着点点星光。',
      summaryEn: 'A snow-white fox gliding across the parquet, its brush dusted with starlight.'
    },
    {
      index: 23, id: 'gingerbread_man', nameZh: '奔跑姜饼人', nameEn: 'Gingerbread Man',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#C97534', accentColor: '#FFF3C9',
      summaryZh: '姜饼长出了糖霜脚丫，一落地就跑了起来。',
      summaryEn: 'Frosted boots sprout on warm gingerbread—the moment it lands, it darts away.'
    },
    {
      index: 24, id: 'christmas_elf', nameZh: '提灯小精灵', nameEn: 'Lantern Elf',
      category: 'CREATURE', spatialRole: 'FLOOR_CREATURE', isBasic: false,
      primaryColor: '#2EA86F', accentColor: '#FFD266',
      summaryZh: '一位提着暖灯的小访客，正忙着检查礼物。',
      summaryEn: 'A tiny green-capped visitor carrying a brass lantern to inspect every gift.'
    },

    // 25-32: Landmarks & Wall Decor
    {
      index: 25, id: 'xmas_tree', nameZh: '客厅圣诞树', nameEn: 'Christmas Tree',
      category: 'LANDMARK_WALL', spatialRole: 'FLOOR_LANDMARK', isBasic: false,
      primaryColor: '#1E8255', accentColor: '#CBEBB4',
      summaryZh: '两枝松木扎下根来，在客厅里长成一棵圣诞树。',
      summaryEn: 'Two pine boughs take root in the right wing of your room, rising 2.05 m tall.'
    },
    {
      index: 26, id: 'fireplace', nameZh: '暖火壁炉', nameEn: 'Cozy Fireplace',
      category: 'LANDMARK_WALL', spatialRole: 'FLOOR_LANDMARK', isBasic: false,
      primaryColor: '#D65C38', accentColor: '#FFD18C',
      summaryZh: '红砖围住跳动的柴火，壁炉架上留着挂袜子的位置。',
      summaryEn: 'An open-hearth brick fireplace with 16-frame fluid fire, four blue-base candles, and stocking hooks.'
    },
    {
      index: 27, id: 'glowing_tree', nameZh: '星光圣诞树', nameEn: 'Glowing Christmas Tree',
      category: 'LANDMARK_WALL', spatialRole: 'FLOOR_LANDMARK', isBasic: false,
      primaryColor: '#36B87C', accentColor: '#FFD152',
      summaryZh: '树顶的星星亮起，枝头的灯也一盏盏醒来。',
      summaryEn: 'The crowning star ignites as warm fairy bulbs awaken along eight ornament boughs.'
    },
    {
      index: 28, id: 'santa_sleigh', nameZh: '驯鹿雪橇', nameEn: "Santa's Sleigh",
      category: 'LANDMARK_WALL', spatialRole: 'FLOOR_LANDMARK', isBasic: false,
      primaryColor: '#C4293B', accentColor: '#F2C161',
      summaryZh: '装满礼物的红雪橇停在身边，等着出发的信号。',
      summaryEn: 'A crimson-and-gilt sleigh stacked with presents, poised for midnight takeoff.'
    },
    {
      index: 29, id: 'wreath', nameZh: '冬青花环', nameEn: 'Holly Wreath',
      category: 'LANDMARK_WALL', spatialRole: 'WALL_DECOR', isBasic: false,
      primaryColor: '#25915B', accentColor: '#E54255',
      summaryZh: '松枝绕成一个圆，系上红蝴蝶结挂到墙边。',
      summaryEn: 'Woven evergreen boughs knotted with crimson silk, snapping cleanly onto your front wall.'
    },
    {
      index: 30, id: 'stockings', nameZh: '暖红圣诞袜', nameEn: 'Christmas Stockings',
      category: 'LANDMARK_WALL', spatialRole: 'WALL_DECOR', isBasic: false,
      primaryColor: '#C72B3E', accentColor: '#FFF0C7',
      summaryZh: '软绒绒的红袜子一字排开，等着装进惊喜。',
      summaryEn: 'Plush crimson stockings lined neatly along your wall or snapped onto the fireplace mantel.'
    },
    {
      index: 31, id: 'ice_window', nameZh: '冰花魔法窗', nameEn: 'Frosted Magic Window',
      category: 'LANDMARK_WALL', spatialRole: 'WALL_DECOR', isBasic: false,
      primaryColor: '#5DAEE8', accentColor: '#FFEBA0',
      summaryZh: '冰花爬上窗棂，窗外露出一小片星夜。',
      summaryEn: 'Delicate fern-frost etches the panes, opening a quiet portal to a starry winter night.'
    },
    {
      index: 32, id: 'fairy_lights', nameZh: '暖金彩灯串', nameEn: 'Warm Fairy Lights',
      category: 'LANDMARK_WALL', spatialRole: 'WALL_DECOR', isBasic: false,
      primaryColor: '#E8B84B', accentColor: '#FFF1BC',
      summaryZh: '一串暖金小灯沿着墙顶亮起，像星星排成了队。',
      summaryEn: 'A draped garland of warm amber bulbs tracing your cornice like queued stars.'
    },

    // 33-36: Room Atmosphere
    {
      index: 33, id: 'snowfall', nameZh: '全屋飘雪', nameEn: 'Room Snowfall',
      category: 'WONDERLAND', spatialRole: 'ROOM_ATMOSPHERE', isBasic: false,
      primaryColor: '#7DC8F0', accentColor: '#F6FBFF',
      summaryZh: '抬头看，细小的雪花正从头顶飘落。',
      summaryEn: 'Look up—seventy-two six-pointed snowflakes begin drifting softly through your room.'
    },
    {
      index: 34, id: 'winter_wonderland', nameZh: '冰雪奇境', nameEn: 'Winter Wonderland',
      category: 'WONDERLAND', spatialRole: 'ROOM_ATMOSPHERE', isBasic: false,
      primaryColor: '#5DC2EB', accentColor: '#CBD4FF',
      summaryZh: '薄霜描出家具的边缘，整个房间披上冬装。',
      summaryEn: 'Icicles line the TV console and a moonlit snow blanket wraps your entire floor.'
    },
    {
      index: 35, id: 'aurora', nameZh: '圣诞极光', nameEn: 'Christmas Aurora',
      category: 'WONDERLAND', spatialRole: 'ROOM_ATMOSPHERE', isBasic: false,
      primaryColor: '#3ED4A5', accentColor: '#B39EFF',
      summaryZh: '翠绿和浅紫色的光带在天花板下缓缓流动。',
      summaryEn: 'Emerald and violet ribbons drift silently beneath your living room ceiling.'
    },
    {
      index: 36, id: 'santa_miracle', nameZh: '圣诞奇迹', nameEn: "Santa's Miracle",
      category: 'WONDERLAND', spatialRole: 'ROOM_ATMOSPHERE', isBasic: false,
      primaryColor: '#F2BE3E', accentColor: '#ED5A5E',
      summaryZh: '极光照亮雪夜，载着礼物的雪橇从头顶飞过。',
      summaryEn: 'Aurora illuminates the drifting snow as reindeer pull a gift-laden sleigh overhead.'
    },

    // 37: V6 Santa Hat
    {
      index: 37, id: 'santa_hat', nameZh: '圣诞绒帽', nameEn: 'Santa Hat',
      category: 'TABLE_GIFT', spatialRole: 'TABLE_PROP', isBasic: false,
      primaryColor: '#D6243B', accentColor: '#FFF9F2',
      summaryZh: '红绒白边的小圣诞帽，既能摆上桌面，也能戴在小动物或圣诞树顶。',
      summaryEn: 'A plush crimson cap with white trim—display it on a table or snap it onto any creature’s head.'
    }
  ];

  // Canonical 56 recipes (33 primary + 23 alternate) matching christmas_recipes.json verbatim
  const RECIPES = [
    { a: 'snow', b: 'snow', result: 'snowman', isPrimary: true },
    { a: 'pine', b: 'pine', result: 'xmas_tree', isPrimary: true },
    { a: 'flame', b: 'flame', result: 'fireplace', isPrimary: true },
    { a: 'starlight', b: 'starlight', result: 'magic_dust', isPrimary: true },
    { a: 'snow', b: 'pine', result: 'penguin', isPrimary: true },
    { a: 'snow', b: 'flame', result: 'cocoa', isPrimary: true },
    { a: 'snow', b: 'starlight', result: 'ice_crystal', isPrimary: true },
    { a: 'pine', b: 'flame', result: 'candle', isPrimary: true },
    { a: 'pine', b: 'starlight', result: 'gift_box', isPrimary: true },
    { a: 'flame', b: 'starlight', result: 'bell', isPrimary: true },
    { a: 'cocoa', b: 'flame', result: 'sugar', isPrimary: true },
    { a: 'cocoa', b: 'snow', result: 'sugar', isPrimary: false },
    { a: 'sugar', b: 'flame', result: 'gingerbread', isPrimary: true },
    { a: 'sugar', b: 'pine', result: 'gingerbread', isPrimary: false },
    { a: 'magic_dust', b: 'flame', result: 'ribbon', isPrimary: true },
    { a: 'gift_box', b: 'flame', result: 'ribbon', isPrimary: false },
    { a: 'ice_crystal', b: 'snow', result: 'frost', isPrimary: true },
    { a: 'sugar', b: 'frost', result: 'candy_cane', isPrimary: true },
    { a: 'sugar', b: 'ice_crystal', result: 'candy_cane', isPrimary: false },
    { a: 'ice_crystal', b: 'snowman', result: 'snow_globe', isPrimary: true },
    { a: 'ice_crystal', b: 'xmas_tree', result: 'snow_globe', isPrimary: false },
    { a: 'gingerbread', b: 'gingerbread', result: 'gingerbread_house', isPrimary: true },
    { a: 'gingerbread', b: 'fireplace', result: 'gingerbread_house', isPrimary: false },
    { a: 'bell', b: 'starlight', result: 'music_box', isPrimary: true },
    { a: 'bell', b: 'gift_box', result: 'music_box', isPrimary: false },
    { a: 'ribbon', b: 'snow', result: 'santa_hat', isPrimary: true },
    { a: 'gift_box', b: 'snow', result: 'santa_hat', isPrimary: false },
    { a: 'bell', b: 'snow', result: 'reindeer', isPrimary: true },
    { a: 'bell', b: 'snowman', result: 'reindeer', isPrimary: false },
    { a: 'frost', b: 'magic_dust', result: 'arctic_fox', isPrimary: true },
    { a: 'ice_crystal', b: 'flame', result: 'arctic_fox', isPrimary: false },
    { a: 'gingerbread', b: 'magic_dust', result: 'gingerbread_man', isPrimary: true },
    { a: 'gingerbread', b: 'starlight', result: 'gingerbread_man', isPrimary: false },
    { a: 'magic_dust', b: 'gift_box', result: 'christmas_elf', isPrimary: true },
    { a: 'magic_dust', b: 'pine', result: 'christmas_elf', isPrimary: false },
    { a: 'xmas_tree', b: 'starlight', result: 'glowing_tree', isPrimary: true },
    { a: 'xmas_tree', b: 'fairy_lights', result: 'glowing_tree', isPrimary: false },
    { a: 'reindeer', b: 'gift_box', result: 'santa_sleigh', isPrimary: true },
    { a: 'reindeer', b: 'starlight', result: 'santa_sleigh', isPrimary: false },
    { a: 'pine', b: 'ribbon', result: 'wreath', isPrimary: true },
    { a: 'pine', b: 'bell', result: 'wreath', isPrimary: false },
    { a: 'fireplace', b: 'ribbon', result: 'stockings', isPrimary: true },
    { a: 'fireplace', b: 'gift_box', result: 'stockings', isPrimary: false },
    { a: 'ice_crystal', b: 'candle', result: 'ice_window', isPrimary: true },
    { a: 'frost', b: 'bell', result: 'ice_window', isPrimary: false },
    { a: 'candle', b: 'starlight', result: 'fairy_lights', isPrimary: true },
    { a: 'candle', b: 'magic_dust', result: 'fairy_lights', isPrimary: false },
    { a: 'frost', b: 'snow', result: 'snowfall', isPrimary: true },
    { a: 'frost', b: 'ice_crystal', result: 'snowfall', isPrimary: false },
    { a: 'snowfall', b: 'ice_crystal', result: 'winter_wonderland', isPrimary: true },
    { a: 'snowfall', b: 'snowman', result: 'winter_wonderland', isPrimary: false },
    { a: 'snowfall', b: 'starlight', result: 'aurora', isPrimary: true },
    { a: 'winter_wonderland', b: 'magic_dust', result: 'aurora', isPrimary: false },
    { a: 'glowing_tree', b: 'santa_sleigh', result: 'santa_miracle', isPrimary: true },
    { a: 'aurora', b: 'glowing_tree', result: 'santa_miracle', isPrimary: false },
    { a: 'aurora', b: 'santa_sleigh', result: 'santa_miracle', isPrimary: false }
  ];

  // 6 Room Wonderland Levels matching README & ChristmasGameStore
  const WONDERLAND_LEVELS = [
    {
      index: 0, code: '01 / 06', titleZh: '初见冬日', titleEn: 'First Frost',
      summaryZh: '冬青星环托起冰雪、松木、暖火与星光四颗基础球，静候全屋点亮。',
      summaryEn: 'The brass holly ring suspends Snow, Pine, Flame, and Starlight in your quiet living room.'
    },
    {
      index: 1, code: '02 / 06', titleZh: '暖桌初饰', titleEn: 'Warm Console',
      summaryZh: '热可可、暖烛、礼盒或绒帽悄然落上电视柜，桌面展台缓缓旋起暖光。',
      summaryEn: 'Hot cocoa, pine candles, and gift boxes settle across your real console in warm display glow.'
    },
    {
      index: 2, code: '03 / 06', titleZh: '萌宠满地', titleEn: 'Floor Companions',
      summaryZh: '蹦跳雪人、围巾企鹅、雪狐与红鼻驯鹿踏入客厅地板，随手可抓起抛飞。',
      summaryEn: 'Snowmen, scarf penguins, starry foxes, and reindeer roam the parquet—pick one up and toss it!'
    },
    {
      index: 3, code: '04 / 06', titleZh: '圣诞主场', titleEn: 'Holiday Stage',
      summaryZh: '16 帧流体真火壁炉与 2.05 米圣诞树拉开 4.17 米双翼，花环与彩灯贴墙亮起。',
      summaryEn: 'An open-hearth fluid fireplace and 2.05 m spruce flank the room as wreaths and fairy lights ignite.'
    },
    {
      index: 4, code: '05 / 06', titleZh: '冰雪奇境', titleEn: 'Winter Wonderland',
      summaryZh: '七十二片六角雪花穿过吊顶飘落，月光雪毯与冰凌悄悄覆满家居边缘。',
      summaryEn: 'Seventy-two six-pointed snowflakes descend across your room as moonlit frost lines the furniture.'
    },
    {
      index: 5, code: '06 / 06', titleZh: '圣诞奇迹', titleEn: 'Christmas Miracle',
      summaryZh: '翡翠极光与贴墙拉花漫过天穹，双驯鹿拉动红金雪橇拖曳星尘越过树梢。',
      summaryEn: 'Emerald aurora sweeps beneath the cornice while reindeer draw Santa’s sleigh over your glowing tree.'
    }
  ];

  // Canonical 25-step DemoDirector script + 4 V6 dress-up beats
  const DEMO_SCRIPT = [
    { kind: 'craft', a: 'pine', b: 'starlight' },           // 1. gift_box
    { kind: 'craft', a: 'snow', b: 'flame' },               // 2. cocoa
    { kind: 'craft', a: 'pine', b: 'flame' },               // 3. candle
    { kind: 'craft', a: 'snow', b: 'snow' },                // 4. snowman
    { kind: 'craft', a: 'snow', b: 'pine' },                // 5. penguin
    { kind: 'craft', a: 'flame', b: 'starlight' },          // 6. bell
    { kind: 'craft', a: 'bell', b: 'snow' },                // 7. reindeer
    { kind: 'craft', a: 'pine', b: 'pine' },                // 8. xmas_tree
    { kind: 'craft', a: 'xmas_tree', b: 'starlight' },      // 9. glowing_tree
    { kind: 'craft', a: 'flame', b: 'flame' },              // 10. fireplace
    { kind: 'craft', a: 'snow', b: 'starlight' },           // 11. ice_crystal
    { kind: 'craft', a: 'ice_crystal', b: 'snowman' },      // 12. snow_globe
    { kind: 'craft', a: 'ice_crystal', b: 'snow' },         // 13. frost
    { kind: 'craft', a: 'frost', b: 'snow' },               // 14. snowfall
    { kind: 'craft', a: 'snowfall', b: 'ice_crystal' },     // 15. winter_wonderland
    { kind: 'craft', a: 'starlight', b: 'starlight' },      // 16. magic_dust
    { kind: 'craft', a: 'frost', b: 'magic_dust' },         // 17. arctic_fox
    { kind: 'craft', a: 'magic_dust', b: 'gift_box' },      // 18. christmas_elf
    { kind: 'craft', a: 'candle', b: 'starlight' },         // 19. fairy_lights
    { kind: 'craft', a: 'magic_dust', b: 'flame' },         // 20. ribbon
    { kind: 'craft', a: 'ribbon', b: 'snow' },              // 21. santa_hat
    { kind: 'dress', target: 'arctic_fox', accessory: 'santa_hat' },
    { kind: 'craft', a: 'pine', b: 'ribbon' },              // 22. wreath
    { kind: 'craft', a: 'snowfall', b: 'starlight' },       // 23. aurora
    { kind: 'craft', a: 'reindeer', b: 'gift_box' },        // 24. santa_sleigh
    { kind: 'craft', a: 'glowing_tree', b: 'santa_sleigh' },// 25. santa_miracle
    { kind: 'dress', target: 'reindeer', accessory: 'santa_hat' },
    { kind: 'dress', target: 'fireplace', accessory: 'stockings' },
    { kind: 'dress', target: 'penguin', accessory: 'santa_hat' }
  ];

  // Indexes
  const ELEMENT_BY_ID = {};
  ELEMENTS.forEach(function (el) { ELEMENT_BY_ID[el.id] = el; });

  const RECIPE_MAP = {};
  const PRIMARY_BY_RESULT = {};
  const RECIPES_BY_RESULT = {};
  const USES_BY_ID = {};

  function pairKey(a, b) {
    return a < b ? a + '|' + b : b + '|' + a;
  }

  RECIPES.forEach(function (r) {
    RECIPE_MAP[pairKey(r.a, r.b)] = r;
    if (r.isPrimary && !PRIMARY_BY_RESULT[r.result]) {
      PRIMARY_BY_RESULT[r.result] = r;
    }
    if (!RECIPES_BY_RESULT[r.result]) RECIPES_BY_RESULT[r.result] = [];
    RECIPES_BY_RESULT[r.result].push(r);

    if (!USES_BY_ID[r.a]) USES_BY_ID[r.a] = [];
    USES_BY_ID[r.a].push(r);
    if (r.b !== r.a) {
      if (!USES_BY_ID[r.b]) USES_BY_ID[r.b] = [];
      USES_BY_ID[r.b].push(r);
    }
  });

  function lookupRecipe(a, b) {
    return RECIPE_MAP[pairKey(a, b)] || null;
  }

  // Matches ChristmasGameStore wonderlandLevel computation (0..5)
  function computeWonderlandLevel(discoveredSet) {
    let lvl = 0;
    let hasTable = false, hasCreature = false, hasLandmarkOrWall = false, hasSnow = false, hasMiracle = false;
    discoveredSet.forEach(function (id) {
      const el = ELEMENT_BY_ID[id];
      if (!el) return;
      if (el.spatialRole === 'TABLE_PROP') hasTable = true;
      if (el.spatialRole === 'FLOOR_CREATURE') hasCreature = true;
      if (el.spatialRole === 'FLOOR_LANDMARK' || el.spatialRole === 'WALL_DECOR') hasLandmarkOrWall = true;
      if (id === 'snowfall' || id === 'winter_wonderland') hasSnow = true;
      if (id === 'aurora' || id === 'santa_miracle') hasMiracle = true;
    });
    if (hasTable) lvl = Math.max(lvl, 1);
    if (hasCreature) lvl = Math.max(lvl, 2);
    if (hasLandmarkOrWall) lvl = Math.max(lvl, 3);
    if (hasSnow) lvl = Math.max(lvl, 4);
    if (hasMiracle) lvl = Math.max(lvl, 5);
    return lvl;
  }

  // Exact port of ChristmasHintEngine.kt
  const HINT_MILESTONES = ['cocoa', 'snowman', 'xmas_tree', 'snowfall', 'aurora'];

  function computeOracleHint(discoveredSet, wonderlandLevel) {
    const visited = {};
    function nextStep(id) {
      if (discoveredSet.has(id) || visited[id]) return null;
      visited[id] = true;
      const primary = PRIMARY_BY_RESULT[id];
      if (!primary) return null;
      if (discoveredSet.has(primary.a) && discoveredSet.has(primary.b)) return primary;
      const alts = RECIPES_BY_RESULT[id] || [];
      for (let i = 0; i < alts.length; i++) {
        if (discoveredSet.has(alts[i].a) && discoveredSet.has(alts[i].b)) return alts[i];
      }
      return nextStep(primary.a) || nextStep(primary.b);
    }

    const startIdx = Math.max(0, Math.min(wonderlandLevel, HINT_MILESTONES.length));
    for (let i = startIdx; i < HINT_MILESTONES.length; i++) {
      const r = nextStep(HINT_MILESTONES[i]);
      if (r) return { type: 'craft', recipe: r };
    }
    const mir = nextStep('santa_miracle');
    if (mir) return { type: 'craft', recipe: mir };

    for (let i = 0; i < ELEMENTS.length; i++) {
      const id = ELEMENTS[i].id;
      if (!discoveredSet.has(id)) {
        const r = nextStep(id);
        if (r) return { type: 'craft', recipe: r };
      }
    }
    return { type: 'complete', recipe: null };
  }

  // 6-Plate Sticky Spatial Theater (adapted to authentic 1:1 & 16:9 captures without cropping!)
  const THEATER_CHAPTERS = [
    {
      numeral: '01 / 06',
      roman: 'I',
      src: './showcase/01_cold_launch.png',
      aspect: 'square',
      titleZh: '冬青星环与零配置开箱',
      titleEn: 'Holly Ring & Zero-Setup Launch',
      descZh: '无需提前扫描房间。应用启动即在 97 面实景客厅的胸前展开浮空冬青星环与暗夜松绿 SpatialUI 面板，贴墙灯槽与电视背光随即柔和亮起。',
      descEn: 'No manual room scan required. At launch, the floating brass holly ring and pine-glass SpatialUI workbench materialize inside a 97-plane living room.',
      specZh: 'DEFAULTSTAGE MIXED  ·  97 REAL PLANES  ·  0 MATERIAL3',
      specEn: 'DEFAULTSTAGE MIXED  ·  97 REAL PLANES  ·  0 MATERIAL3',
      plateLabelZh: 'PLATE I · COLD LAUNCH & FLOATING HOLLY RING',
      plateLabelEn: 'PLATE I · COLD LAUNCH & FLOATING HOLLY RING'
    },
    {
      numeral: '02 / 06',
      roman: 'II',
      src: './showcase/05_hero_closeup.png',
      aspect: 'wide',
      titleZh: '暖火加暖火，点燃流体炭火壁炉',
      titleEn: 'Open-Hearth Fluid Fire & Blue-Base Candles',
      descZh: '四层透明流体真火包裹两层加算炽白内芯，32 张环面周期噪声贴图以 20 fps 零堆分配流转。炉台四支蓝底烛火摇曳，古铜挡火栏前倒映暖橙余辉。',
      descEn: 'Thirty-two toroidal noise RGBA flipbooks animate four flame layers, glowing ember logs, and four blue-base mantel tapers at 20 fps with zero per-frame allocations.',
      specZh: '暖火 + 暖火 → 暖火壁炉  ·  6,488 TRIS  ·  32 RGBA FRAMES',
      specEn: 'FLAME + FLAME → FIREPLACE  ·  6,488 TRIS  ·  32 RGBA FRAMES',
      plateLabelZh: 'PLATE II · OPEN-HEARTH FLUID FIREPLACE CLOSEUP (16:9)',
      plateLabelEn: 'PLATE II · OPEN-HEARTH FLUID FIREPLACE CLOSEUP (16:9)'
    },
    {
      numeral: '03 / 06',
      roman: 'III',
      src: './showcase/16_drag_fireplace.png',
      aspect: 'wide',
      titleZh: '裸手与射线直接挪移家具',
      titleEn: 'Direct 3D Relocation & Floor Snap Rings',
      descZh: '不满意壁炉或礼盒的落位？在三维空间直接捏住拖动，脚下立即亮起双层鎏金吸附光圈；松手稳稳落位，每次可旋转 45° 并持久化写入房间存档。',
      descEn: 'Pinch or ray-grab any fireplace, tree, or tabletop gift to move it across real surfaces. Twin golden snap rings preview placement and persist 45° rotations.',
      specZh: 'DIRECT 3D GRAB  ·  DUAL GOLD SNAP RING  ·  45° ROTATION',
      specEn: 'DIRECT 3D GRAB  ·  DUAL GOLD SNAP RING  ·  45° ROTATION',
      plateLabelZh: 'PLATE III · CONTROLLER RAY DRAGGING LIVE FIREPLACE (16:9)',
      plateLabelEn: 'PLATE III · CONTROLLER RAY DRAGGING LIVE FIREPLACE (16:9)'
    },
    {
      numeral: '04 / 06',
      roman: 'IV',
      src: './showcase/17_grab_throw_creature.png',
      aspect: 'wide',
      titleZh: '抓起扑腾雪狐，甩手抛飞全屋',
      titleEn: 'Tossable Creatures & Squash-Stretch Physics',
      descZh: '掌心托起戴绒帽的星尾雪狐，四只小爪子在半空急切扑腾；轻轻一甩，它沿 −9.8 m/s² 重力抛物线飞越客厅，触壁反弹后 Q 弹落地，欢呼着重新加入巡游。',
      descEn: 'Lift the starry-tailed Arctic Fox mid-air as its paws paddle frantically. Flick to launch it on a −9.8 m/s² parabolic arc with wall rebounds and squash-stretch landing.',
      specZh: '−9.8 M/S² PARABOLA  ·  1,254 RIG POSE CHECKS  ·  BOIDS PATROL',
      specEn: '−9.8 M/S² PARABOLA  ·  1,254 RIG POSE CHECKS  ·  BOIDS PATROL',
      plateLabelZh: 'PLATE IV · MID-AIR FOX TOSS & PARABOLIC FLIGHT (16:9)',
      plateLabelEn: 'PLATE IV · MID-AIR FOX TOSS & PARABOLIC FLIGHT (16:9)'
    },
    {
      numeral: '05 / 06',
      roman: 'V',
      src: './showcase/14_v6_fireplace_stockings.png',
      aspect: 'square',
      titleZh: '一顶圣诞绒帽，四只炉边小袜',
      titleEn: 'Skeletal Hat Binding & Mantel Stockings',
      descZh: '第 37 号元素「圣诞绒帽」拖向小伙伴头顶即刻磁吸绑定头部骨骼 rig.headNode，奔跑抛飞永不脱位；壁炉台沿四枚黄铜挂钩与树梢八处枝点皆可随心装扮。',
      descEn: 'Element #37 Santa Hat magnetically snaps to creature head bones (rig.headNode) through leaps and tosses, while four fireplace hooks hold plush mini stockings.',
      specZh: '红金丝带 + 冰雪 → 圣诞绒帽  ·  RIG.HEADNODE  ·  MAX 32 ACCESSORIES',
      specEn: 'RIBBON + SNOW → SANTA HAT  ·  RIG.HEADNODE  ·  MAX 32 ACCESSORIES',
      plateLabelZh: 'PLATE V · MANTEL STOCKINGS & HAT-WEARING COMPANIONS',
      plateLabelEn: 'PLATE V · MANTEL STOCKINGS & HAT-WEARING COMPANIONS'
    },
    {
      numeral: '06 / 06',
      roman: 'VI',
      src: './showcase/04_demo_finale.png',
      aspect: 'square',
      titleZh: '全屋圣诞奇迹 · 雪橇越过墙角拉花',
      titleEn: 'Christmas Miracle & Cornice-Wrapping Garland',
      descZh: '贴墙拉花紧贴吊顶石膏线并在墙角自然回折 ±90°；星光圣诞树与驯鹿雪橇相融瞬间，七十二片雪花飘落，红金雪橇拖曳星尘掠过整间屋宇。',
      descEn: 'Evergreen garlands wrap ±90° around real room corners as Glowing Tree + Sleigh awaken snowfall, ceiling aurora, and Santa’s flying sleigh overhead.',
      specZh: '星光圣诞树 + 驯鹿雪橇 → 圣诞奇迹  ·  6/6 WONDERLAND',
      specEn: 'GLOWING TREE + SLEIGH → MIRACLE  ·  6/6 WONDERLAND',
      plateLabelZh: 'PLATE VI · FULL-ROOM NIGHT LIVING ROOM FINALE (97 PLANES)',
      plateLabelEn: 'PLATE VI · FULL-ROOM NIGHT LIVING ROOM FINALE (97 PLANES)'
    }
  ];

  // 4-Room Spatial Adaptation Gallery
  const ROOM_GALLERY = [
    {
      id: 'living_night',
      src: './showcase/04_demo_finale.png',
      planes: '97 PLANES',
      titleZh: '夜间客厅',
      titleEn: 'Night Living Room',
      noteZh: '97 面实景 · 壁炉与 2.05m 树分列 4.17m 双翼，拉花沿吊顶石膏线回折 ±90°。',
      noteEn: '97 planes · Fireplace and 2.05 m spruce span 4.17 m wings as garland wraps ±90° along the cornice.'
    },
    {
      id: 'living_day',
      src: './showcase/09_scene_livingroom_day.png',
      planes: '97 PLANES',
      titleZh: '日间客厅',
      titleEn: 'Daylight Living Room',
      noteZh: '97 面实景 · 明亮自然光下暗夜松绿 SpatialUI 仍保持高对比度清晰可读。',
      noteEn: '97 planes · Pine-glass SpatialUI maintains crisp legibility even in bright daylight pass-through.'
    },
    {
      id: 'bedroom',
      src: './showcase/10_scene_bedroom_night.png',
      planes: '57 PLANES',
      titleZh: '紧凑圣诞卧室',
      titleEn: 'Cozy Bedroom',
      noteZh: '57 面紧凑房型 · 圣诞树自动收进右侧拱门凹位，花环居于床头画框正中。',
      noteEn: '57 planes · Tree tucks cleanly into the recessed alcove while wreath centers on the headboard art.'
    },
    {
      id: 'museum',
      src: './showcase/11_scene_museum_night.png',
      planes: '71 PLANES',
      titleZh: '宏大展厅',
      titleEn: 'Grand Museum Hall',
      noteZh: '71 面开阔空间 · 无近距前桌时不伪造桌板，摆件落位真实地板展陈区，拉花跨越高拱门。',
      noteEn: '71 planes · Without a front table, gifts display directly on the real floor with zero fake surfaces.'
    }
  ];

  // Three Real 1080p60 Films Hosted Directly in ./showcase/
  const CINEMA_REELS = [
    {
      id: 'store_v8',
      num: 'REEL 01',
      duration: '00:38.5',
      spec: '1080P · 60 FPS · BLENDER 5.3 CG × PICO MR · 33 SFX',
      titleZh: 'PICO Store 旗舰商业宣传片 V8',
      titleEn: 'PICO Store Flagship Commercial Trailer V8',
      descZh: '22 秒 Blender 5.3 Metal EEVEE 真 3D CG（528 帧）无缝衔接三套房型 PICO OS 6 实景，配暖冬华尔兹、交响预告曲与 33 处帧同步交互音效。',
      descEn: '22 seconds of Blender 5.3 Metal EEVEE 3D CG (528 frames) seamlessly cross-cut with three real PICO OS 6 room captures, scored with waltz, orchestra, and 33 synced SFX.',
      poster: './showcase/store_trailer_preview.gif',
      posterStill: './pages/hero_hearth.jpg',
      videoSrc: './showcase/ChristmasGenesisLab_Store_Trailer.mp4',
      sizeLabel: '25.3 MB'
    },
    {
      id: 'four_rooms',
      num: 'REEL 02',
      duration: '00:33.2',
      spec: '1080P · 60 FPS · 4 ROOM PRESETS · 21 SFX',
      titleZh: '四景实机巡游 · 跟着雪橇走过四间屋子',
      titleEn: 'Four-Room Live Tour · Follow the Sleigh',
      descZh: '从夜间客厅开箱、30 秒自动炼金演化到日间客厅、圣诞卧室与宏大展厅，全程 0.35s 叠化衔接，展示零配置全房型空间自适应。',
      descEn: 'Unedited spatial adaptation across Night Living Room, Daylight Living Room, Cozy Bedroom, and Grand Museum Hall bridged by 0.35s dissolves.',
      poster: './showcase/demo_preview.gif',
      posterStill: './showcase/04_demo_finale.png',
      videoSrc: './showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4',
      sizeLabel: '22.5 MB'
    },
    {
      id: 'interaction',
      num: 'REEL 03',
      duration: '00:23.5',
      spec: '1080P · 60 FPS · MANUAL RAY INTERACTION · 20 SFX',
      titleZh: 'V6 手柄射线实操 · 拖拽挪位 · 抛飞 · 磁吸装扮',
      titleEn: 'V6 Live Controller Interaction · Drag, Toss & Snap',
      descZh: '手动模式连续实操三段 V6 深度交互：拖动燃烧壁炉挪位、抛飞扑腾雪狐与驯鹿、将圣诞绒帽与炉边小袜磁吸戴上伙伴头顶与台沿。',
      descEn: 'Continuous manual-mode spatial capture: sliding the crackling hearth, tossing the fox and reindeer, and snapping hats & stockings onto skeletal joints.',
      poster: './showcase/interaction_demo.gif',
      posterStill: './showcase/16_drag_fireplace.png',
      videoSrc: './showcase/ChristmasGenesisLab_Interaction_Demo.mp4',
      sizeLabel: '15.7 MB'
    }
  ];

  // V8 7-Act Commercial Trailer Timecodes
  const TRAILER_ACTS = [
    { time: '00:00', zh: '旺火壁炉开场', en: 'Hearth Opening' },
    { time: '00:03.5', zh: 'Blender 双手炼金', en: 'Two-Hand Alchemy' },
    { time: '00:09.0', zh: '直接抓取挪移壁炉', en: 'Grab Hearth & Gifts' },
    { time: '00:14.0', zh: '掌心雪狐抛飞回弹', en: 'Arctic Fox Toss' },
    { time: '00:19.5', zh: '驯鹿戴帽与壁炉挂袜', en: 'Hats & Stockings' },
    { time: '00:22.5', zh: '三房型 PICO MR 实景', en: '3-Room MR Live' },
    { time: '00:29.7', zh: '驯鹿雪橇大终幕', en: 'Sleigh Miracle Finale' }
  ];

  global.CHRISTMAS_DATA = {
    BASE_IDS: BASE_IDS,
    CATEGORIES: CATEGORIES,
    ROLE_LABELS: ROLE_LABELS,
    ELEMENTS: ELEMENTS,
    ELEMENT_BY_ID: ELEMENT_BY_ID,
    RECIPES: RECIPES,
    PRIMARY_BY_RESULT: PRIMARY_BY_RESULT,
    RECIPES_BY_RESULT: RECIPES_BY_RESULT,
    USES_BY_ID: USES_BY_ID,
    WONDERLAND_LEVELS: WONDERLAND_LEVELS,
    DEMO_SCRIPT: DEMO_SCRIPT,
    THEATER_CHAPTERS: THEATER_CHAPTERS,
    ROOM_GALLERY: ROOM_GALLERY,
    CINEMA_REELS: CINEMA_REELS,
    TRAILER_ACTS: TRAILER_ACTS,
    lookupRecipe: lookupRecipe,
    computeWonderlandLevel: computeWonderlandLevel,
    computeOracleHint: computeOracleHint
  };
})(window);
