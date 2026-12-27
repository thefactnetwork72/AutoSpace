package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.myspace.app.domain.Scene
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.random.Random

/**
 * Offline procedural scene illustrator. Builds a scene-specific illustrated background
 * from the storyboard prompt; it performs no network requests and needs no API key.
 */
enum class IllustrationStyle {
    STICK_FIGURE, COMIC, PAPER_CUTOUT, PIXEL_ART, SKETCH, FLAT_VECTOR, STORYBOOK, WATERCOLOR, CLAY_3D, NEON, CHALKBOARD, ANIME, BLUEPRINT, STAINED_GLASS, VINTAGE_POSTER, LOW_POLY, MOSAIC, INK_WASH, POP_ART, UKIYO_E, ORIGAMI, LINOCUT, PASTEL, NEWSPAPER, SYNTHWAVE, SILHOUETTE, LINE_ART, GEOMETRIC, EMBROIDERY, CRAYON,
    ART_DECO, BAUHAUS, MEMPHIS, GOUACHE, TEMPERA, FRESCO, GRAFFITI, STENCIL, WOODBLOCK, ETCHING, CHARCOAL, PENCIL_COLOR, OIL_PAINT, ACRYLIC, GOLD_LEAF, ART_NOUVEAU, CUBISM, SURREALISM, IMPRESSIONIST, EXPRESSIONIST, MINIMALIST, MAXIMALIST, DUOTONE, TRITONE, MONOCHROME, SEPIA, GRAYSCALE, PASTEL_GOTHIC, DREAMCORE, COTTAGECORE, CYBERPUNK, STEAMPUNK, SOLARPUNK, RETRO_FUTURE, SPACE_AGE, VAPORWAVE, Y2K, TECHNICAL_INK, COMIC_HALFTONE, MANGA_SCREEN, CHILDRENS_BOOK, FAIRYTALE, FOLK_ART, TRIBAL_PATTERN, MANDALA, KALEIDOSCOPE, PSYCHEDELIC, FRACTAL, OP_ART, ISOMETRIC, DIORAMA, PAPER_QUILLING, PAPER_MACHE, FELT_CRAFT, KNITTED, PATCHWORK, QUILTED, BEADED, CERAMIC_GLAZE, PORCELAIN, CHROME, HOLOGRAPHIC, IRIDESCENT, METALLIC, GLITCH, DATAMOSH, VHS, RISOGRAPH, SCREEN_PRINT, BLUE_INK
}

class SceneIllustrator {

    private data class ActivityEntry(val phrase: String, val actionId: Int)

    // 540 distinct action + context combinations, mapped to reusable animation grammars.
    // This keeps the catalog lightweight while selecting an appropriate body-motion family.
    private val activityCatalog: List<ActivityEntry> = listOf(
        Triple("walking", 1, listOf("to school", "through a market", "across a bridge", "along a beach", "through a forest", "up a hill", "down a street", "around a park", "to the bus stop", "across a village", "through a corridor", "into a classroom", "toward a friend", "beside a river", "across a field", "through a station", "around a garden", "on a mountain trail")),
        Triple("running", 2, listOf("through a park", "across a field", "down a street", "up a hill", "to catch a bus", "toward the finish line", "around a track", "through a forest", "across a bridge", "along a beach", "away from danger", "toward a friend", "up the stairs", "through a market", "across a playground", "on a running track", "to the station", "down a country lane")),
        Triple("jumping", 27, listOf("over a puddle", "over a fence", "onto a platform", "across a stream", "for joy", "over a hurdle", "from a low wall", "on a trampoline", "across a gap", "over a log", "into a pool", "onto a step", "over a rope", "across a ditch", "for a basketball shot", "to reach a branch", "over a small obstacle", "during a game")),
        Triple("climbing", 28, listOf("up a ladder", "up a tree", "up a hill", "over a rocky ledge", "up a rope", "onto a stage", "up a staircase", "over a wall", "up a mountain path", "onto a platform", "up a scaffold", "out of a ditch", "up a steep slope", "onto a rooftop", "up a climbing frame", "over a boulder", "up a tower", "to reach a shelf")),
        Triple("crawling", 29, listOf("under a table", "through a tunnel", "across the floor", "under a fence", "through tall grass", "under a barrier", "across a mat", "through a narrow passage", "under a bed", "toward a toy", "through a play tunnel", "across sand", "under a rope", "through a cave", "across a room", "under branches", "through a low opening", "toward a hiding place")),
        Triple("cycling", 30, listOf("to school", "through a park", "along a country road", "up a hill", "down a slope", "around a track", "across a bridge", "through a village", "along a riverside path", "to the market", "through a forest trail", "on a cycling lane", "around a neighborhood", "to the station", "across a field path", "along the coast", "through city streets", "on a mountain trail")),
        Triple("swimming", 31, listOf("across a pool", "underwater", "in a lake", "through calm water", "toward the shore", "across a river", "in a swimming lane", "through ocean waves", "to a floating ring", "across a pond", "in a water race", "toward a boat", "through a lagoon", "in a training pool", "to the pool edge", "across a water channel", "in a diving pool", "through a gentle current")),
        Triple("driving", 32, listOf("a car through town", "a bus on a route", "a tractor across a field", "a truck up a hill", "a scooter through traffic", "a van to work", "an ambulance to hospital", "a taxi to the station", "a jeep on a trail", "a delivery vehicle", "a car into a garage", "a bus around a corner", "a tractor along a farm road", "a truck through a village", "a vehicle across a bridge", "a car along the coast", "a minibus to school", "a vehicle through a tunnel")),
        Triple("pushing", 33, listOf("a heavy cart", "a shopping trolley", "a stalled car", "a wheelbarrow", "a large box", "a stuck door", "a loaded wagon", "a furniture cabinet", "a bicycle uphill", "a hospital wheelchair", "a handcart", "a heavy table", "a garden mower", "a delivery trolley", "a toy car", "a crate across the floor", "a swing", "a broken-down vehicle")),
        Triple("pulling", 34, listOf("a rope", "a heavy cart", "a suitcase", "a wagon", "a stuck drawer", "a bucket from a well", "a hand trolley", "a boat to shore", "a loaded sled", "a garden hose", "a heavy door", "a luggage case", "a wooden cart", "a cable", "a fabric curtain", "a farm plough", "a box on a strap", "a chair across the room")),
        Triple("throwing", 35, listOf("a ball to a friend", "a frisbee across a field", "a basketball toward a hoop", "a paper plane", "a beanbag at a target", "a ball over a net", "a rope to a partner", "a ring toward a peg", "a snowball", "a soft toy", "a cricket ball", "a football across the pitch", "a tennis ball", "a shuttlecock by hand", "a life ring toward water", "a cushion onto a sofa", "a rolled towel", "a ball into a basket")),
        Triple("catching", 36, listOf("a flying ball", "a frisbee", "a falling object", "a cricket ball", "a football pass", "a basketball rebound", "a tossed beanbag", "a soft toy", "a falling hat", "a water balloon", "a tennis ball", "a shuttlecock", "a ring thrown by a friend", "a bouncing ball", "a flying cushion", "a ball near the boundary", "a tossed scarf", "a falling book")),
        Triple("kicking", 37, listOf("a football toward goal", "a ball across a field", "a penalty shot", "a rolling ball", "a football pass", "a ball into a net", "a practice ball", "a ball along the ground", "a target ball", "a ball during warmup", "a ball toward a teammate", "a ball over a line", "a beach ball", "a ball around a cone", "a ball into a corner", "a ball during training", "a moving ball", "a goal-bound shot")),
        Triple("dancing", 12, listOf("to folk music", "with a partner", "in a circle", "on a stage", "at a celebration", "to classical music", "to a lively beat", "with graceful turns", "at a wedding", "in a group", "with rhythmic steps", "under festival lights", "to a drum beat", "with spinning movements", "in a street performance", "at a school event", "with expressive hand gestures", "during a cultural show")),
        Triple("marching", 59, listOf("in a parade", "with a school band", "across a field", "in formation", "along a street", "toward a stage", "during a drill", "with synchronized steps", "through a campus", "at a ceremony", "around a ground", "in a group", "along a route", "toward a flag", "during practice", "through a courtyard", "in a procession", "at a sports event")),
        Triple("skating", 53, listOf("around an ice rink", "along a smooth path", "through a skate park", "across a plaza", "around cones", "on a skating track", "along a promenade", "through a rink", "over a gentle ramp", "across a smooth floor", "in a skating race", "around a curve", "past other skaters", "on a roller track", "through a practice course", "along a waterfront", "in a park", "on an indoor rink")),
        Triple("rowing", 54, listOf("across a lake", "along a river", "toward the shore", "in a racing boat", "with a team", "through calm water", "against a current", "across a pond", "in a training shell", "toward a dock", "along a canal", "in a boat race", "through a waterway", "around a buoy", "near a riverbank", "across a reservoir", "in synchronized strokes", "toward a finish line")),
        Triple("horse riding", 55, listOf("along a country trail", "across a meadow", "through a forest", "on a riding track", "along a beach", "over a low jump", "through a village", "up a gentle hill", "around an arena", "across open land", "on a mountain path", "toward a stable", "during a lesson", "in a horse show", "along a riverside", "through a ranch", "across a field", "on a countryside road")),
        Triple("sneaking", 58, listOf("past a sleeping guard", "through a quiet hallway", "behind a wall", "across a dark room", "through a garden", "past a doorway", "toward a hidden box", "behind a tree", "through a silent corridor", "around a corner", "past a sleeping pet", "into a quiet room", "behind a curtain", "across a courtyard", "toward a hiding place", "through a narrow passage", "past a window", "along a shadowy path")),
        Triple("skipping rope", 56, listOf("during warmup", "in a school yard", "to a steady rhythm", "during a workout", "in a fitness class", "at a playground", "with quick footwork", "in a training session", "during a sports drill", "on a garden path", "at a competition", "with a partner", "in a park", "to music", "during exercise", "on a court", "at a gym", "for endurance training")),
        Triple("kneeling", 60, listOf("beside a flower bed", "to tie a shoe", "beside a child", "to inspect a plant", "on a prayer mat", "to pick up an object", "beside a toolbox", "to help a friend", "near a garden row", "to examine the floor", "beside a pet", "to arrange books", "to speak to a child", "near a low shelf", "to fasten a wheel", "to plant a seed", "beside a chair", "to offer assistance")),
        Triple("digging", 52, listOf("a hole in the garden", "a trench in soil", "a planting bed", "a small pit", "through soft earth", "around a tree", "a channel for water", "a hole for a post", "a garden row", "a foundation trench", "a vegetable patch", "a place for a sapling", "a drainage channel", "a shallow well", "a hole in sand", "a compost pit", "a flower bed", "a small ditch")),
        Triple("gardening", 16, listOf("by watering flowers", "while planting seeds", "while trimming hedges", "while pruning a rose", "while potting plants", "while raking leaves", "while digging soil", "while harvesting vegetables", "while planting a tree", "while arranging pots", "while removing weeds", "while spreading compost", "while mowing grass", "while transplanting seedlings", "while tending a lawn", "while picking flowers", "while cleaning a garden", "while tying climbing vines")),
        Triple("cooking", 15, listOf("while stirring soup", "while chopping vegetables", "while kneading dough", "while rolling flatbread", "while frying vegetables", "while baking bread", "while preparing tea", "while washing rice", "while mixing batter", "while serving a meal", "while flipping pancakes", "while seasoning a dish", "while making salad", "while stirring a pot", "while preparing lunch", "while decorating a cake", "while making noodles", "while plating food")),
        Triple("cleaning", 20, listOf("while sweeping a room", "while mopping the floor", "while dusting shelves", "while washing windows", "while wiping a table", "while vacuuming a carpet", "while cleaning a kitchen", "while scrubbing tiles", "while polishing shoes", "while washing dishes", "while folding laundry", "while arranging books", "while cleaning a mirror", "while wiping a counter", "while brushing a rug", "while tidying a bedroom", "while collecting litter", "while washing a vehicle")),
        Triple("painting", 19, listOf("while painting a wall", "while coloring a picture", "while sketching a portrait", "while painting a fence", "while decorating a pot", "while drawing a landscape", "while painting a sign", "while filling a canvas", "while making a mural", "while painting a door", "while coloring a poster", "while drawing a cartoon", "while painting a flower", "while sketching a building", "while decorating a card", "while painting a toy", "while making a watercolor", "while adding details to art")),
        Triple("typing", 48, listOf("on a laptop", "at an office desk", "while writing a report", "while entering data", "while chatting online", "while coding a program", "while preparing a document", "while updating a spreadsheet", "while sending an email", "while writing notes", "at a reception desk", "while editing a story", "while filling a form", "while preparing slides", "while entering records", "while writing a message", "while searching a database", "while working remotely")),
        Triple("reading", 13, listOf("a storybook", "a newspaper", "a textbook", "a map", "a letter", "a magazine", "a recipe", "a notice board", "a research paper", "a comic book", "a travel guide", "a diary", "a menu", "a report", "a poem", "a manual", "a brochure", "a library book")),
        Triple("writing", 8, listOf("a diary entry", "a school essay", "a letter to a friend", "a shopping list", "a story", "a report", "a postcard", "a poem", "a homework answer", "a journal note", "a business plan", "a greeting card", "a recipe", "a message", "a classroom note", "a travel journal", "a form", "a research summary")),
        Triple("exercising", 21, listOf("with dumbbells", "with a barbell", "doing push-ups", "doing squats", "doing sit-ups", "on a treadmill", "with resistance bands", "doing lunges", "on a yoga mat", "doing jumping jacks", "with a medicine ball", "doing stretches", "on an exercise bike", "doing planks", "with kettlebells", "during aerobics", "doing step-ups", "with a fitness trainer")),
        Triple("praying", 39, listOf("on a prayer mat", "with folded hands", "in a quiet room", "at a place of worship", "with family", "before a meal", "during a ceremony", "in a peaceful garden", "with head bowed", "in silent reflection", "at sunrise", "in a group gathering", "with eyes closed", "beside a window", "during a moment of gratitude", "in a meditation hall", "at a community event", "in a quiet corner")),
        Triple("hugging", 40, listOf("a family member", "a close friend", "a child", "a parent", "a grandparent", "a teammate", "a returning traveler", "a sibling", "a loved one", "a classmate", "a colleague", "a partner", "a crying child", "a friend at reunion", "a relative", "a pet", "a neighbor", "a person in celebration"))
    ).flatMap { (verb, actionId, contexts) ->
        contexts.map { context -> ActivityEntry("$verb $context", actionId) }
    }

    // 250+ additional offline props. Each entry is: id|prompt keywords|visual family.
    private val expandedObjectCatalog = listOf(
        "shirt|shirt,कपड़े,clothes,clothing|clothing",
        "tshirt|tshirt|clothing",
        "jacket|jacket|clothing",
        "coat|coat|clothing",
        "dress|dress|clothing",
        "gown|gown|clothing",
        "saree|saree,साड़ी|clothing",
        "kurta|kurta|clothing",
        "kurti|kurti|clothing",
        "trousers|trousers|clothing",
        "jeans|jeans|clothing",
        "shorts|shorts|clothing",
        "skirt|skirt|clothing",
        "sweater|sweater|clothing",
        "hoodie|hoodie|clothing",
        "scarf|scarf|clothing",
        "tie|tie|clothing",
        "belt|belt|clothing",
        "cap|cap|clothing",
        "hat|hat|clothing",
        "gloves|gloves|clothing",
        "socks|socks,मोज़े|clothing",
        "uniform|uniform|clothing",
        "raincoat|raincoat|clothing",
        "apron|apron|clothing",
        "shoes|shoes,जूते,shoe|footwear",
        "sneakers|sneakers|footwear",
        "boots|boots,बूट|footwear",
        "sandals|sandals|footwear",
        "slippers|slippers|footwear",
        "heels|heels|footwear",
        "flip_flops|flip flops,flip_flops|footwear",
        "loafers|loafers|footwear",
        "running_shoes|running shoes,running_shoes|footwear",
        "school_shoes|school shoes,school_shoes|footwear",
        "safety_boots|safety boots,safety_boots|footwear",
        "hiking_boots|hiking boots,hiking_boots|footwear",
        "formal_shoes|formal shoes,formal_shoes|footwear",
        "sports_shoes|sports shoes,sports_shoes|footwear",
        "clogs|clogs|footwear",
        "moccasins|moccasins|footwear",
        "ankle_boots|ankle boots,ankle_boots|footwear",
        "wellington_boots|wellington boots,wellington_boots|footwear",
        "shoe_polish|shoe polish,shoe_polish|footwear",
        "shoelaces|shoelaces|footwear",
        "hammer|hammer,हथौड़ा|hand_tools",
        "wrench|wrench,रिंच,spanner|hand_tools",
        "spanner|spanner,पाना|hand_tools",
        "screwdriver|screwdriver,पेचकस|hand_tools",
        "pliers|pliers,प्लास|hand_tools",
        "wire_cutter|wire cutter,wire_cutter|hand_tools",
        "handsaw|handsaw|hand_tools",
        "hacksaw|hacksaw|hand_tools",
        "chisel|chisel|hand_tools",
        "hand_drill|hand drill,hand_drill|hand_tools",
        "tape_measure|tape measure,tape_measure|hand_tools",
        "measuring_tape|measuring tape,measuring_tape|hand_tools",
        "level|level|hand_tools",
        "utility_knife|utility knife,utility_knife|hand_tools",
        "claw_hammer|claw hammer,claw_hammer|hand_tools",
        "rubber_mallet|rubber mallet,rubber_mallet|hand_tools",
        "adjustable_wrench|adjustable wrench,adjustable_wrench|hand_tools",
        "socket_wrench|socket wrench,socket_wrench|hand_tools",
        "allen_key|allen key,allen_key|hand_tools",
        "hex_key|hex key,hex_key|hand_tools",
        "file_tool|file tool,file_tool|hand_tools",
        "clamp|clamp|hand_tools",
        "vise|vise|hand_tools",
        "crowbar|crowbar|hand_tools",
        "pry_bar|pry bar,pry_bar|hand_tools",
        "paint_scraper|paint scraper,paint_scraper|hand_tools",
        "putty_knife|putty knife,putty_knife|hand_tools",
        "staple_gun|staple gun,staple_gun|hand_tools",
        "electric_drill|electric drill,electric_drill|power_tools",
        "impact_driver|impact driver,impact_driver|power_tools",
        "circular_saw|circular saw,circular_saw|power_tools",
        "jigsaw|jigsaw|power_tools",
        "angle_grinder|angle grinder,angle_grinder|power_tools",
        "sander|sander|power_tools",
        "heat_gun|heat gun,heat_gun|power_tools",
        "chainsaw|chainsaw|power_tools",
        "nail_gun|nail gun,nail_gun|power_tools",
        "air_compressor|air compressor,air_compressor|power_tools",
        "rotary_tool|rotary tool,rotary_tool|power_tools",
        "power_washer|power washer,power_washer|power_tools",
        "welding_machine|welding machine,welding_machine|power_tools",
        "bench_grinder|bench grinder,bench_grinder|power_tools",
        "table_saw|table saw,table_saw|power_tools",
        "saucepan|saucepan|kitchen",
        "frying_pan|frying pan,frying_pan|kitchen",
        "pressure_cooker|pressure cooker,pressure_cooker|kitchen",
        "kettle|kettle|kitchen",
        "teapot|teapot|kitchen",
        "plate|plate|kitchen",
        "bowl|bowl|kitchen",
        "spoon|spoon|kitchen",
        "fork|fork|kitchen",
        "knife|knife,चाकू|kitchen",
        "ladle|ladle|kitchen",
        "spatula|spatula|kitchen",
        "whisk|whisk|kitchen",
        "rolling_pin|rolling pin,rolling_pin|kitchen",
        "cutting_board|cutting board,cutting_board|kitchen",
        "colander|colander|kitchen",
        "grater|grater|kitchen",
        "peeler|peeler|kitchen",
        "mixer|mixer|kitchen",
        "blender|blender|kitchen",
        "toaster|toaster|kitchen",
        "refrigerator|refrigerator|kitchen",
        "oven|oven|kitchen",
        "lunchbox|lunchbox|kitchen",
        "sofa|sofa|furniture",
        "armchair|armchair|furniture",
        "stool|stool|furniture",
        "dining_table|dining table,dining_table|furniture",
        "desk|desk|furniture",
        "wardrobe|wardrobe|furniture",
        "cupboard|cupboard|furniture",
        "bookshelf|bookshelf|furniture",
        "bed|bed|furniture",
        "bunk_bed|bunk bed,bunk_bed|furniture",
        "mattress|mattress|furniture",
        "drawer|drawer|furniture",
        "cabinet|cabinet|furniture",
        "bench|bench|furniture",
        "side_table|side table,side_table|furniture",
        "coffee_table|coffee table,coffee_table|furniture",
        "shoe_rack|shoe rack,shoe_rack|furniture",
        "coat_stand|coat stand,coat_stand|furniture",
        "dresser|dresser|furniture",
        "shelf|shelf|furniture",
        "television|television|electronics",
        "monitor|monitor|electronics",
        "keyboard|keyboard|electronics",
        "mouse|mouse|electronics",
        "printer|printer|electronics",
        "speaker|speaker|electronics",
        "headphones|headphones|electronics",
        "earbuds|earbuds|electronics",
        "tablet|tablet|electronics",
        "smartwatch|smartwatch|electronics",
        "charger|charger|electronics",
        "power_bank|power bank,power_bank|electronics",
        "router|router|electronics",
        "remote_control|remote control,remote_control|electronics",
        "flashlight|flashlight|electronics",
        "desk_fan|desk fan,desk_fan|electronics",
        "air_conditioner|air conditioner,air_conditioner|electronics",
        "washing_machine|washing machine,washing_machine|electronics",
        "microwave|microwave|electronics",
        "vacuum_cleaner|vacuum cleaner,vacuum_cleaner|electronics",
        "cricket_bat|cricket bat,cricket_bat,बल्ला|sports",
        "cricket_ball|cricket ball,cricket_ball|sports",
        "stumps|stumps|sports",
        "football|football,फुटबॉल|sports",
        "basketball|basketball|sports",
        "volleyball|volleyball|sports",
        "tennis_racket|tennis racket,tennis_racket|sports",
        "badminton_racket|badminton racket,badminton_racket|sports",
        "shuttlecock|shuttlecock|sports",
        "hockey_stick|hockey stick,hockey_stick|sports",
        "baseball_bat|baseball bat,baseball_bat|sports",
        "golf_club|golf club,golf_club|sports",
        "skateboard|skateboard|sports",
        "skipping_rope|skipping rope,skipping_rope|sports",
        "dumbbell|dumbbell|sports",
        "barbell|barbell|sports",
        "yoga_mat|yoga mat,yoga_mat|sports",
        "helmet|helmet|sports",
        "boxing_gloves|boxing gloves,boxing_gloves|sports",
        "frisbee|frisbee|sports",
        "watering_can|watering can,watering_can|garden",
        "garden_hose|garden hose,garden_hose|garden",
        "spade|spade,फावड़ा|garden",
        "shovel|shovel,बेलचा|garden",
        "rake|rake,रेक|garden",
        "hoe|hoe|garden",
        "pruning_shears|pruning shears,pruning_shears|garden",
        "garden_fork|garden fork,garden_fork|garden",
        "lawn_mower|lawn mower,lawn_mower|garden",
        "wheelbarrow|wheelbarrow|garden",
        "flower_pot|flower pot,flower_pot|garden",
        "seed_packet|seed packet,seed_packet|garden",
        "plant_sprayer|plant sprayer,plant_sprayer|garden",
        "garden_gloves|garden gloves,garden_gloves|garden",
        "trowel|trowel|garden",
        "axe|axe,कुल्हाड़ी|garden",
        "sickle|sickle,दरांती|garden",
        "pitchfork|pitchfork|garden",
        "hedge_trimmer|hedge trimmer,hedge_trimmer|garden",
        "compost_bin|compost bin,compost_bin|garden",
        "brick|brick|construction",
        "cement_bag|cement bag,cement_bag|construction",
        "paint_bucket|paint bucket,paint_bucket|construction",
        "paint_brush|paint brush,paint_brush,ब्रश|construction",
        "paint_roller|paint roller,paint_roller|construction",
        "ladder|ladder,सीढ़ी|construction",
        "scaffolding|scaffolding|construction",
        "wheelbarrow|wheelbarrow|construction",
        "concrete_mixer|concrete mixer,concrete_mixer|construction",
        "hard_hat|hard hat,hard_hat|construction",
        "safety_vest|safety vest,safety_vest|construction",
        "safety_goggles|safety goggles,safety_goggles|construction",
        "pipe|pipe|construction",
        "wood_plank|wood plank,wood_plank|construction",
        "steel_beam|steel beam,steel_beam|construction",
        "tile|tile|construction",
        "roof_shingle|roof shingle,roof_shingle|construction",
        "tool_belt|tool belt,tool_belt|construction",
        "measuring_square|measuring square,measuring_square|construction",
        "plumb_bob|plumb bob,plumb_bob|construction",
        "scooter|scooter|transport",
        "bicycle_helmet|bicycle helmet,bicycle_helmet|transport",
        "car_tire|car tire,car_tire|transport",
        "steering_wheel|steering wheel,steering_wheel|transport",
        "car_battery|car battery,car_battery|transport",
        "fuel_can|fuel can,fuel_can|transport",
        "traffic_cone|traffic cone,traffic_cone|transport",
        "road_sign|road sign,road_sign|transport",
        "bus|bus|transport",
        "truck|truck|transport",
        "van|van|transport",
        "tractor|tractor|transport",
        "rickshaw|rickshaw|transport",
        "delivery_cart|delivery cart,delivery_cart|transport",
        "shopping_cart|shopping cart,shopping_cart|transport",
        "stroller|stroller|transport",
        "skateboard_ramp|skateboard ramp,skateboard_ramp|transport",
        "suitcase_trolley|suitcase trolley,suitcase_trolley|transport",
        "life_jacket|life jacket,life_jacket|transport",
        "paddle|paddle|transport",
        "pencil|pencil|office_school",
        "pen|pen|office_school",
        "marker|marker|office_school",
        "crayon|crayon|office_school",
        "eraser|eraser|office_school",
        "ruler|ruler|office_school",
        "notebook|notebook|office_school",
        "diary|diary|office_school",
        "folder|folder|office_school",
        "clipboard|clipboard|office_school",
        "scissors|scissors,कैंची|office_school",
        "glue_bottle|glue bottle,glue_bottle|office_school",
        "stapler|stapler|office_school",
        "paper_clip|paper clip,paper_clip|office_school",
        "calculator|calculator|office_school",
        "school_bag|school bag,school_bag|office_school",
        "lunch_bag|lunch bag,lunch_bag|office_school",
        "globe|globe|office_school",
        "whiteboard|whiteboard|office_school",
        "chalk|chalk|office_school",
        "animal_dog|dog,puppy,कुत्ता|animals",
        "animal_cat|cat,kitten,बिल्ली|animals",
        "animal_lion|lion,शेर|animals",
        "animal_tiger|tiger,बाघ|animals",
        "animal_elephant|elephant,हाथी|animals",
        "animal_giraffe|giraffe,जिराफ|animals",
        "animal_zebra|zebra,ज़ेब्रा|animals",
        "animal_horse|horse,घोड़ा|animals",
        "animal_cow|cow,गाय|animals",
        "animal_buffalo|buffalo,भैंस|animals",
        "animal_goat|goat,बकरी|animals",
        "animal_sheep|sheep,भेड़|animals",
        "animal_camel|camel,ऊँट|animals",
        "animal_deer|deer,हिरण|animals",
        "animal_monkey|monkey,बंदर|animals",
        "animal_gorilla|gorilla|animals",
        "animal_bear|bear,भालू|animals",
        "animal_panda|panda|animals",
        "animal_fox|fox,लोमड़ी|animals",
        "animal_wolf|wolf,भेड़िया|animals",
        "animal_rabbit|rabbit,bunny,खरगोश|animals",
        "animal_squirrel|squirrel,गिलहरी|animals",
        "animal_mouse|mouse,चूहा|animals",
        "animal_hedgehog|hedgehog|animals",
        "animal_kangaroo|kangaroo|animals",
        "animal_koala|koala|animals",
        "animal_pig|pig,सूअर|animals",
        "animal_donkey|donkey,गधा|animals",
        "animal_dog_puppy|puppy dog|animals",
        "animal_chicken|chicken,मुर्गी|animals",
        "animal_rooster|rooster,मुर्गा|animals",
        "animal_duck|duck,बतख|animals",
        "animal_goose|goose|animals",
        "animal_peacock|peacock,मोर|animals",
        "animal_parrot|parrot,तोता|animals",
        "animal_eagle|eagle,गरुड़|animals",
        "animal_owl|owl,उल्लू|animals",
        "animal_pigeon|pigeon,कबूतर|animals",
        "animal_swan|swan,हंस|animals",
        "animal_flamingo|flamingo|animals",
        "animal_penguin|penguin|animals",
        "animal_crocodile|crocodile,मगरमच्छ|animals",
        "animal_turtle|turtle,कछुआ|animals",
        "animal_snake|snake,साँप|animals",
        "animal_frog|frog,मेंढक|animals",
        "animal_dolphin|dolphin,डॉल्फिन|animals",
        "animal_whale|whale,व्हेल|animals",
        "animal_shark|shark,शार्क|animals",
        "animal_octopus|octopus,ऑक्टोपस|animals",
        "animal_butterfly|butterfly,तितली|animals",
        "vehicle_car|car,automobile,कार|vehicles",
        "vehicle_sedan|sedan|vehicles",
        "vehicle_suv|suv|vehicles",
        "vehicle_sports_car|sports car|vehicles",
        "vehicle_vintage_car|vintage car|vehicles",
        "vehicle_taxi|taxi,cab|vehicles",
        "vehicle_police_car|police car|vehicles",
        "vehicle_ambulance|ambulance,एम्बुलेंस|vehicles",
        "vehicle_fire_engine|fire engine,fire truck|vehicles",
        "vehicle_bus|bus,बस|vehicles",
        "vehicle_school_bus|school bus|vehicles",
        "vehicle_minibus|minibus|vehicles",
        "vehicle_coach|coach bus|vehicles",
        "vehicle_truck|truck,ट्रक|vehicles",
        "vehicle_pickup|pickup truck|vehicles",
        "vehicle_tanker|tanker truck|vehicles",
        "vehicle_garbage_truck|garbage truck|vehicles",
        "vehicle_tractor|tractor,ट्रैक्टर|vehicles",
        "vehicle_harvester|combine harvester|vehicles",
        "vehicle_motorcycle|motorcycle,motorbike,मोटरसाइकिल|vehicles",
        "vehicle_scooter|scooter,स्कूटर|vehicles",
        "vehicle_moped|moped|vehicles",
        "vehicle_auto_rickshaw|auto rickshaw,ऑटो|vehicles",
        "vehicle_cycle_rickshaw|cycle rickshaw|vehicles",
        "vehicle_bicycle|bicycle,cycle,साइकिल|vehicles",
        "vehicle_mountain_bike|mountain bike|vehicles",
        "vehicle_train|train,रेल|vehicles",
        "vehicle_metro|metro train|vehicles",
        "vehicle_tram|tram|vehicles",
        "vehicle_locomotive|locomotive|vehicles",
        "vehicle_airplane|airplane,plane,हवाई जहाज|vehicles",
        "vehicle_jet|jet aircraft|vehicles",
        "vehicle_helicopter|helicopter,हेलीकॉप्टर|vehicles",
        "vehicle_hot_air_balloon|hot air balloon|vehicles",
        "vehicle_glider|glider|vehicles",
        "vehicle_drone|drone|vehicles",
        "vehicle_rocket|rocket,रॉकेट|vehicles",
        "vehicle_spaceship|spaceship|vehicles",
        "vehicle_boat|boat,नाव|vehicles",
        "vehicle_ship|ship,जहाज|vehicles",
        "vehicle_sailboat|sailboat|vehicles",
        "vehicle_ferry|ferry|vehicles",
        "vehicle_yacht|yacht|vehicles",
        "vehicle_submarine|submarine,पनडुब्बी|vehicles",
        "vehicle_canoe|canoe|vehicles",
        "vehicle_kayak|kayak|vehicles",
        "vehicle_jet_ski|jet ski|vehicles",
        "vehicle_snowmobile|snowmobile|vehicles",
        "vehicle_golf_cart|golf cart|vehicles",
        "vehicle_forklift|forklift|vehicles",
        "food_apple|apple,सेब|food_agriculture",
        "food_banana|banana,केला|food_agriculture",
        "food_orange|orange fruit,संतरा|food_agriculture",
        "food_mango|mango,आम|food_agriculture",
        "food_grapes|grapes,अंगूर|food_agriculture",
        "food_watermelon|watermelon,तरबूज|food_agriculture",
        "food_papaya|papaya,पपीता|food_agriculture",
        "food_pineapple|pineapple,अनानास|food_agriculture",
        "food_strawberry|strawberry|food_agriculture",
        "food_coconut|coconut,नारियल|food_agriculture",
        "food_guava|guava,अमरूद|food_agriculture",
        "food_pomegranate|pomegranate,अनार|food_agriculture",
        "food_lemon|lemon,नींबू|food_agriculture",
        "food_potato|potato,आलू|food_agriculture",
        "food_tomato|tomato,टमाटर|food_agriculture",
        "food_onion|onion,प्याज|food_agriculture",
        "food_carrot|carrot,गाजर|food_agriculture",
        "food_cauliflower|cauliflower,फूलगोभी|food_agriculture",
        "food_cabbage|cabbage,पत्तागोभी|food_agriculture",
        "food_spinach|spinach,पालक|food_agriculture",
        "food_brinjal|eggplant,brinjal,बैंगन|food_agriculture",
        "food_cucumber|cucumber,खीरा|food_agriculture",
        "food_chilli|chilli,मिर्च|food_agriculture",
        "food_peas|peas,मटर|food_agriculture",
        "food_corn|corn,maize,मक्का|food_agriculture",
        "food_wheat|wheat,गेहूं|food_agriculture",
        "food_rice|rice,चावल|food_agriculture",
        "food_millet|millet,बाजरा|food_agriculture",
        "food_lentils|lentils,दाल|food_agriculture",
        "food_chickpeas|chickpeas,चना|food_agriculture",
        "food_bread|bread,रोटी|food_agriculture",
        "food_rice_bowl|cooked rice bowl|food_agriculture",
        "food_pizza|pizza|food_agriculture",
        "food_burger|burger|food_agriculture",
        "food_sandwich|sandwich|food_agriculture",
        "food_noodles|noodles|food_agriculture",
        "food_pasta|pasta|food_agriculture",
        "food_samosa|samosa,समोसा|food_agriculture",
        "food_dosa|dosa,डोसा|food_agriculture",
        "food_idli|idli,इडली|food_agriculture",
        "food_pancake|pancake|food_agriculture",
        "food_cake|cake,केक|food_agriculture",
        "food_ice_cream|ice cream|food_agriculture",
        "food_milk|milk,दूध|food_agriculture",
        "food_egg|egg,अंडा|food_agriculture",
        "food_cheese|cheese|food_agriculture",
        "food_honey|honey,शहद|food_agriculture",
        "food_farmer_plough|plough,हल|food_agriculture",
        "food_seedling_tray|seedling tray|food_agriculture",
        "food_grain_sack|grain sack,अनाज की बोरी|food_agriculture",
        "medical_stethoscope|stethoscope,स्टेथोस्कोप|medical",
        "medical_thermometer|thermometer,थर्मामीटर|medical",
        "medical_syringe|syringe,सिरिंज|medical",
        "medical_bandage|bandage,पट्टी|medical",
        "medical_first_aid|first aid kit,प्राथमिक उपचार|medical",
        "medical_wheelchair|wheelchair,व्हीलचेयर|medical",
        "medical_crutches|crutches,बैसाखी|medical",
        "medical_walker|walking frame,walker|medical",
        "medical_hospital_bed|hospital bed|medical",
        "medical_iv_stand|iv stand,drip stand|medical",
        "medical_iv_bag|iv bag|medical",
        "medical_oxygen_cylinder|oxygen cylinder|medical",
        "medical_oxygen_mask|oxygen mask|medical",
        "medical_inhaler|inhaler|medical",
        "medical_blood_pressure|blood pressure monitor|medical",
        "medical_pulse_oximeter|pulse oximeter|medical",
        "medical_glucometer|glucometer,blood sugar meter|medical",
        "medical_stethoscope_case|medical kit|medical",
        "medical_scalpel|scalpel|medical",
        "medical_forceps|forceps|medical",
        "medical_tweezers|medical tweezers|medical",
        "medical_surgical_scissors|surgical scissors|medical",
        "medical_surgical_mask|surgical mask|medical",
        "medical_gloves|medical gloves|medical",
        "medical_lab_coat|lab coat|medical",
        "medical_microscope|microscope,सूक्ष्मदर्शी|medical",
        "medical_test_tube|test tube|medical",
        "medical_beaker|laboratory beaker|medical",
        "medical_flask|lab flask|medical",
        "medical_petrii|petri dish|medical",
        "medical_xray|x ray,x-ray|medical",
        "medical_scan_machine|mri scanner|medical",
        "medical_ultrasound|ultrasound machine|medical",
        "medical_ecg|ecg machine|medical",
        "medical_defibrillator|defibrillator|medical",
        "medical_dental_chair|dental chair|medical",
        "medical_dental_mirror|dental mirror|medical",
        "medical_tooth_model|tooth model|medical",
        "medical_hearing_aid|hearing aid|medical",
        "medical_prosthetic_leg|prosthetic leg|medical",
        "medical_eye_chart|eye chart|medical",
        "medical_glasses|medical glasses|medical",
        "medical_medicine_bottle|medicine bottle|medical",
        "medical_pill_blister|pill blister|medical",
        "medical_tablet_pill|medicine pill|medical",
        "medical_vaccine_vial|vaccine vial|medical",
        "medical_urine_cup|specimen cup|medical",
        "medical_stretcher|stretcher|medical",
        "medical_ambulance_bag|emergency medical bag|medical",
        "medical_sanitizer|hand sanitizer|medical",
        "music_acoustic_guitar|acoustic guitar,गिटार|music",
        "music_electric_guitar|electric guitar|music",
        "music_bass_guitar|bass guitar|music",
        "music_piano|piano,पियानो|music",
        "music_keyboard|musical keyboard|music",
        "music_grand_piano|grand piano|music",
        "music_violin|violin,वायलिन|music",
        "music_cello|cello|music",
        "music_ukulele|ukulele|music",
        "music_harp|harp|music",
        "music_flute|flute,बांसुरी|music",
        "music_bansuri|bansuri,बांसुरी|music",
        "music_clarinet|clarinet|music",
        "music_saxophone|saxophone|music",
        "music_trumpet|trumpet|music",
        "music_trombone|trombone|music",
        "music_tuba|tuba|music",
        "music_harmonica|harmonica|music",
        "music_accordion|accordion|music",
        "music_sitar|sitar,सितार|music",
        "music_tabla|tabla,तबला|music",
        "music_dholak|dholak,ढोलक|music",
        "music_dhol|dhol,ढोल|music",
        "music_mridangam|mridangam|music",
        "music_mridanga|mridanga|music",
        "music_drum_kit|drum kit|music",
        "music_snare_drum|snare drum|music",
        "music_bass_drum|bass drum|music",
        "music_cymbals|cymbals|music",
        "music_tambourine|tambourine|music",
        "music_xylophone|xylophone|music",
        "music_marimba|marimba|music",
        "music_synthesizer|synthesizer|music",
        "music_dj_deck|dj controller,dj deck|music",
        "music_turntable|turntable|music",
        "music_microphone|microphone,माइक|music",
        "music_studio_headphones|studio headphones|music",
        "music_speaker|music speaker|music",
        "music_amplifier|guitar amplifier|music",
        "music_music_stand|music stand|music",
        "music_sheet_music|sheet music|music",
        "music_metronome|metronome|music",
        "music_tuning_fork|tuning fork|music",
        "music_triangle|musical triangle|music",
        "music_castanets|castanets|music",
        "music_maracas|maracas|music",
        "music_bell|handbell,musical bell|music",
        "music_kazoo|kazoo|music",
        "music_recorder|recorder flute|music",
        "music_ocarina|ocarina|music",
        "nature_oak_tree|oak tree,ओक का पेड़|nature",
        "nature_pine_tree|pine tree,चीड़|nature",
        "nature_palm_tree|palm tree,ताड़|nature",
        "nature_banyan|banyan tree,बरगद|nature",
        "nature_neem|neem tree,नीम|nature",
        "nature_bamboo|bamboo,बांस|nature",
        "nature_cactus|cactus,कैक्टस|nature",
        "nature_sunflower|sunflower,सूरजमुखी|nature",
        "nature_rose|rose,गुलाब|nature",
        "nature_lotus|lotus,कमल|nature",
        "nature_tulip|tulip|nature",
        "nature_daisy|daisy|nature",
        "nature_lily|lily|nature",
        "nature_marigold|marigold,गेंदा|nature",
        "nature_mushroom|mushroom,कुकुरमुत्ता|nature",
        "nature_fern|fern|nature",
        "nature_grass|grass,घास|nature",
        "nature_vine|vine,बेल|nature",
        "nature_ivy|ivy|nature",
        "nature_rock|rock,चट्टान|nature",
        "nature_boulder|boulder|nature",
        "nature_pebble|pebble,कंकड़|nature",
        "nature_mountain_peak|mountain peak,पहाड़|nature",
        "nature_volcano|volcano,ज्वालामुखी|nature",
        "nature_waterfall|waterfall,झरना|nature",
        "nature_river|river,नदी|nature",
        "nature_lake|lake,झील|nature",
        "nature_pond|pond,तालाब|nature",
        "nature_stream|stream,नाला|nature",
        "nature_ocean_wave|ocean wave,समुद्र की लहर|nature",
        "nature_beach_sand|beach sand,रेत|nature",
        "nature_snowflake|snowflake,बर्फ का फाहा|nature",
        "nature_iceberg|iceberg,हिमखंड|nature",
        "nature_cloud|cloud,बादल|nature",
        "nature_rainbow|rainbow,इंद्रधनुष|nature",
        "nature_lightning|lightning,बिजली|nature",
        "nature_sun|sun,सूरज|nature",
        "nature_moon|moon,चाँद|nature",
        "nature_stars|stars,तारे|nature",
        "nature_planet|planet,ग्रह|nature",
        "nature_comet|comet,धूमकेतु|nature",
        "nature_galaxy|galaxy,आकाशगंगा|nature",
        "nature_cave|cave,गुफा|nature",
        "nature_desert_dune|desert dune,रेगिस्तान|nature",
        "nature_ice_cave|ice cave|nature",
        "nature_reef|coral reef,मूंगा चट्टान|nature",
        "nature_seaweed|seaweed,समुद्री शैवाल|nature",
        "nature_seashell|seashell,सीप|nature",
        "nature_nest|bird nest,घोंसला|nature",
        "nature_fallen_leaves|fallen leaves,सूखे पत्ते|nature",
    )
    /** Resolve story props during preparation so rendering consumes a saved manifest. */
    fun preparePropAssets(scene: Scene): List<PreparedPropAsset> {
        val ids = preparePropIds(scene)
        val prompt = listOf(scene.narration, scene.visualPrompt, scene.actionDescription,
            scene.objectDescriptions.joinToString(" "), scene.subjectDescription,
            scene.environmentDescription).joinToString(" ").lowercase()
        val random = Random(scene.id xor prompt.hashCode())
        return ids.mapIndexed { index, id ->
            val scale = (0.72f + random.nextFloat() * 0.32f) * 1.20f
            PreparedPropAsset(
                assetId = id,
                anchorX = if (index % 2 == 0) (48f + index * 20f) / 720f else (720f - 145f - index * 15f) / 720f,
                groundY = 0.90f,
                scale = scale,
                phaseOffset = index * 1.37f + (scene.id % 7),
                motionType = when (id) {
                    "ball" -> "bounce_roll"
                    "bicycle" -> "wheel_rotation"
                    "plant", "tree", "flower", "sailboat", "boat", "candle" -> "sway"
                    else -> "static_anchor"
                }
            )
        }
    }

    /**
     * Measure the non-transparent silhouette of a prepared prop sprite.
     * Bounds are normalized to the sprite canvas and stored in the scene manifest.
     */
    fun measurePreparedPropBounds(asset: PreparedPropAsset): FloatArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            val spriteAsset = asset.copy(anchorX = 0.20f, groundY = 0.78f, scale = 1f)
            drawSceneProps(
                Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG), asset.assetId,
                256, 256, false, 0, 0f, listOf(asset.assetId), listOf(spriteAsset)
            )
            var minX = 256
            var minY = 256
            var maxX = -1
            var maxY = -1
            val row = IntArray(256)
            for (y in 0 until 256) {
                bitmap.getPixels(row, 0, 256, 0, y, 256, 1)
                for (x in 0 until 256) {
                    if ((row[x] ushr 24) > 12) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return floatArrayOf(0f, 0f, 1f, 1f)
            return floatArrayOf(
                minX / 256f, minY / 256f,
                (maxX + 1) / 256f, (maxY + 1) / 256f
            )
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Rasterize each prepared prop into transparent, reusable animation frames.
     * These files are created during the preparation stage, before video rendering.
     */
    fun preparePropSpriteFrames(asset: PreparedPropAsset, outputDir: File): List<File> {
        outputDir.mkdirs()
        val frameCount = when (asset.motionType) {
            "wheel_rotation" -> 12
            "bounce_roll", "sway" -> 8
            else -> 1
        }
        val output = mutableListOf<File>()
        repeat(frameCount) { frame ->
            val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            try {
                val spriteAsset = asset.copy(anchorX = 0.20f, groundY = 0.78f, scale = 1f)
                drawSceneProps(
                    Canvas(bitmap),
                    Paint(Paint.ANTI_ALIAS_FLAG),
                    asset.assetId,
                    256,
                    256,
                    false,
                    0,
                    frame.toFloat() / frameCount,
                    listOf(asset.assetId),
                    listOf(spriteAsset)
                )
                val file = File(outputDir, "frame_${frame.toString().padStart(2, '0')}.png")
                FileOutputStream(file).use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "Could not save prepared prop sprite: ${file.name}"
                    }
                }
                output += file
            } finally {
                bitmap.recycle()
            }
        }
        check(output.isNotEmpty() && output.all { it.isFile && it.length() > 0L }) {
            "Prepared prop sprite frames are incomplete for ${asset.assetId}."
        }
        return output
    }

    fun preparePropIds(scene: Scene): List<String> {
        val prompt = listOf(
            scene.narration, scene.visualPrompt, scene.actionDescription,
            scene.subjectDescription, scene.objectDescriptions.joinToString(" "),
            scene.environmentDescription
        ).joinToString(" ").lowercase()
        val explicitKeywords = linkedMapOf(
            "bicycle" to listOf("bicycle", "bike", "cycling", "cycle", "साइकिल", "साइकल"),
            "box" to listOf("cardboard box", "box", "carton", "package", "crate", "डिब्बा", "बक्सा", "कार्टन"),
            "book" to listOf("book", "किताब", "पुस्तक"),
            "laptop" to listOf("laptop", "computer", "कंप्यूटर"),
            "phone" to listOf("phone", "mobile", "फोन", "मोबाइल"),
            "bag" to listOf("bag", "backpack", "बैग", "झोला"),
            "car" to listOf("car", "vehicle", "गाड़ी", "कार"),
            "boat" to listOf("boat", "ship", "नाव", "जहाज"),
            "ball" to listOf("ball", "football", "गेंद"),
            "umbrella" to listOf("umbrella", "छाता"),
            "cup" to listOf("cup", "tea", "coffee", "कप", "चाय"),
            "clock" to listOf("clock", "घड़ी"),
            "house" to listOf("house", "home", "घर", "मकान"),
            "camera" to listOf("camera", "कैमरा"),
            "guitar" to listOf("guitar", "गिटार"),
            "basket" to listOf("basket", "टोकरी"),
            "suitcase" to listOf("suitcase", "सूटकेस"),
            "motorcycle" to listOf("motorcycle", "motorbike", "मोटरसाइकिल"),
            "train" to listOf("train", "रेल", "ट्रेन"),
            "airplane" to listOf("airplane", "plane", "हवाई जहाज"),
            "tractor" to listOf("tractor", "ट्रैक्टर"),
            "chair" to listOf("chair", "कुर्सी"),
            "sofa" to listOf("sofa", "couch", "सोफा")
        )
        val matches = (explicitKeywords.mapNotNull { (id, words) ->
            if (words.any { prompt.contains(it) }) id else null
        } + expandedObjectCatalog.mapNotNull { entry ->
            val parts = entry.split('|')
            val id = parts.firstOrNull().orEmpty()
            val words = parts.getOrNull(1).orEmpty().split(',')
            if (words.any { it.isNotBlank() && prompt.contains(it.lowercase()) }) id else null
        }).distinct()
        return matches.sortedBy { id ->
            val words = explicitKeywords[id].orEmpty() +
                expandedObjectCatalog.firstOrNull { it.startsWith("$id|") }
                    ?.split('|')?.getOrNull(1)?.split(',').orEmpty()
            words.mapNotNull { prompt.indexOf(it.lowercase()).takeIf { at -> at >= 0 } }.minOrNull()
                ?: Int.MAX_VALUE
        }.take(8)
    }

    fun create(scene: Scene, output: File, includeStaticSubject: Boolean = true, style: IllustrationStyle = IllustrationStyle.FLAT_VECTOR, includeSceneElements: Boolean = true, targetWidth: Int = 720, targetHeight: Int = 1280) {
        output.parentFile?.mkdirs()
        val width = targetWidth.coerceAtLeast(180)
        val height = targetHeight.coerceAtLeast(320)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Drawing helpers already use the requested output dimensions; do not scale again.
        val seed = (scene.visualPrompt + scene.subjectDescription + scene.actionDescription + scene.objectDescriptions.joinToString() + scene.environmentDescription + scene.id).hashCode()
        val random = Random(seed)
        // The concise English scene description controls the visible illustration.
        // Use both the spoken beat and its visual description when selecting visible
        // subjects and props; otherwise Hindi narration details can be silently ignored.
        val prompt = "${scene.visualPrompt} ${scene.narration} ${scene.subjectDescription} ${scene.actionDescription} ${scene.objectDescriptions.joinToString(" ")} ${scene.environmentDescription}".lowercase()
        // Classify environments from both English visual prompts and Hindi narration.
        val night = listOf("night", "midnight", "dark", "stars", "moon", "रात", "अंधेरा", "चाँद", "तारे").any(prompt::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "stage", "concert", "music venue", "studio", "कमरा", "घर", "रसोई", "दफ्तर", "कार्यालय", "कक्षा", "मंच").any(prompt::contains)
        val city = listOf("city", "town", "street", "building", "urban", "road", "market", "शहर", "सड़क", "बाजार", "दुकान", "गली", "स्टेशन").any(prompt::contains)
        val water = listOf("sea", "ocean", "river", "lake", "beach", "water", "boat", "समुद्र", "नदी", "झील", "तालाब", "नाव", "पानी").any(prompt::contains)
        val mountain = listOf("mountain", "hill", "valley", "forest", "village", "nature", "पहाड़", "पर्वत", "घाटी", "जंगल", "वन", "गाँव", "खेत", "पेड़").any(prompt::contains)
        val warm = listOf("sunset", "sunrise", "hope", "dream", "success", "golden", "सूर्योदय", "सूर्यास्त", "सफलता", "सपना", "उम्मीद").any(prompt::contains)

        // Scene-specific atmosphere: use a deterministic palette derived from the
        // actual scene text so different stories do not all inherit the same blue sky.
        val paletteVariant = random.nextInt(6)
        val top = when {
            night -> intArrayOf(0xFF101B3D.toInt(), 0xFF211B3D.toInt(), 0xFF102A38.toInt())[paletteVariant % 3]
            warm -> intArrayOf(0xFFEF8B65.toInt(), 0xFFB96B62.toInt(), 0xFFDAA45B.toInt())[paletteVariant % 3]
            else -> intArrayOf(
                0xFF4D9FD1.toInt(), 0xFF5A9E91.toInt(), 0xFF8A9CCB.toInt(),
                0xFF6E9DB8.toInt(), 0xFFB58C9C.toInt(), 0xFF789B73.toInt()
            )[paletteVariant]
        }
        val bottom = when {
            night -> intArrayOf(0xFF29345A.toInt(), 0xFF3A2E52.toInt(), 0xFF1D4650.toInt())[paletteVariant % 3]
            warm -> intArrayOf(0xFFFFD19A.toInt(), 0xFFE6B3A2.toInt(), 0xFFF2C77F.toInt())[paletteVariant % 3]
            else -> intArrayOf(
                0xFFB9E2E9.toInt(), 0xFFC4E1D1.toInt(), 0xFFD5D8F0.toInt(),
                0xFFC7DCE8.toInt(), 0xFFE6D2DA.toInt(), 0xFFD4E2B8.toInt()
            )[paletteVariant]
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        // Sun / moon and soft atmospheric glow.
        val orbX = width * (0.66f + random.nextFloat() * 0.16f)
        val orbY = height * (0.18f + random.nextFloat() * 0.12f)
        paint.color = if (night) 0xFFE7EAF4.toInt() else 0xFFFFE5A3.toInt()
        canvas.drawCircle(orbX, orbY, 76f, paint)
        paint.color = if (night) 0x22DDE7FF else 0x22FFF2C7
        canvas.drawCircle(orbX, orbY, 112f, paint)

        if (!night) {
            repeat(5) {
                val x = random.nextInt(-80, width + 80).toFloat()
                val y = random.nextInt(90, 430).toFloat()
                paint.color = 0x55FFFFFF
                canvas.drawOval(RectF(x, y, x + 130f, y + 32f), paint)
                canvas.drawOval(RectF(x + 30f, y - 18f, x + 100f, y + 35f), paint)
            }
        } else {
            repeat(70) {
                paint.color = 0x99FFFFFF.toInt()
                val x = random.nextInt(width).toFloat()
                val y = random.nextInt((height * 0.52f).toInt()).toFloat()
                canvas.drawCircle(x, y, random.nextFloat() * 2.2f + 0.6f, paint)
            }
        }

        if (indoor) {
            drawRoom(canvas, paint, random, width, height, night)
        } else {
            drawHills(canvas, paint, random, width, height, mountain, warm)
            if (water) drawWater(canvas, paint, width, height, night)
            if (city) drawCity(canvas, paint, random, width, height, night)
            if (mountain && !city) drawTrees(canvas, paint, random, width, height)
            drawForeground(canvas, paint, width, height, city, water)
            drawEnvironmentDetails(canvas, paint, random, width, height, night, city, water, mountain)
        }
        if (includeStaticSubject) drawStorySubjects(canvas, paint, prompt, width, height, night, indoor, city, scene.characterSeed)
        if (includeSceneElements) {
            drawSceneProps(canvas, paint, prompt, width, height, indoor, scene.id, 0f)
            drawSupportingCharacters(canvas, paint, prompt, width, height, scene.characterSeed, scene.id, 0f)
        }

        // Subtle vignette gives the illustrated scene depth without covering details.
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f,
            intArrayOf(0x33000000, 0x00000000, 0x33000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun drawHills(c: Canvas, p: Paint, r: Random, w: Int, h: Int, nature: Boolean, warm: Boolean) {
        val horizon = h * 0.58f
        p.color = if (nature) 0xFF527C69.toInt() else if (warm) 0xFFB97862.toInt() else 0xFF7899A0.toInt()
        val back = Path().apply {
            moveTo(0f, horizon)
            var x = 0f
            while (x <= w) { lineTo(x, horizon - r.nextInt(30, 210)); x += 90f }
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }
        c.drawPath(back, p)
        p.color = if (nature) 0xFF315D4C.toInt() else if (warm) 0xFF8E6A57.toInt() else 0xFF587E78.toInt()
        val front = Path().apply {
            moveTo(0f, h * 0.72f)
            var x = 0f
            while (x <= w) { lineTo(x, h * 0.72f - r.nextInt(10, 115)); x += 65f }
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }
        c.drawPath(front, p)
    }

    private fun drawWater(c: Canvas, p: Paint, w: Int, h: Int, night: Boolean) {
        p.color = if (night) 0xFF243F59.toInt() else 0xFF3F9EAD.toInt()
        c.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), p)
        p.color = 0x66E5F5F3
        for (i in 0..22) {
            val y = h * 0.65f + i * 25f
            val x = (i * 47 % w).toFloat()
            c.drawRoundRect(RectF(x, y, x + 70f + (i % 4) * 18f, y + 4f), 3f, 3f, p)
        }
    }

    private fun drawCity(c: Canvas, p: Paint, r: Random, w: Int, h: Int, night: Boolean) {
        var x = -12f
        while (x < w) {
            val bw = r.nextInt(42, 105).toFloat()
            val bh = r.nextInt(130, 360).toFloat()
            val top = h * 0.67f - bh
            p.color = if (night) 0xFF202D43.toInt() else 0xFF526B79.toInt()
            c.drawRect(x, top, x + bw, h * 0.68f, p)
            p.color = if (night) 0xFFFFD98A.toInt() else 0x668FE0E4
            var wy = top + 24f
            while (wy < h * 0.65f) {
                var wx = x + 12f
                while (wx < x + bw - 8f) {
                    c.drawRect(wx, wy, wx + 9f, wy + 15f, p)
                    wx += 22f
                }
                wy += 34f
            }
            x += bw + 8f
        }
    }

    private fun drawTrees(c: Canvas, p: Paint, r: Random, w: Int, h: Int) {
        repeat(18) {
            val x = r.nextInt(w).toFloat()
            val y = h * (0.60f + r.nextFloat() * 0.25f)
            val size = r.nextInt(35, 85).toFloat()
            p.color = 0xFF493D32.toInt()
            c.drawRect(x - 5f, y, x + 5f, y + size, p)
            p.color = if (it % 2 == 0) 0xFF244F40.toInt() else 0xFF35664B.toInt()
            c.drawCircle(x, y - 12f, size * 0.55f, p)
        }
    }

    /** Adds restrained mid-ground and foreground detail without obscuring story subjects. */
    private fun drawEnvironmentDetails(
        c: Canvas, p: Paint, r: Random, w: Int, h: Int,
        night: Boolean, city: Boolean, water: Boolean, nature: Boolean
    ) {
        val horizon = h * 0.68f
        if (city) {
            // Distant skyline creates a second depth plane behind the main buildings.
            p.color = if (night) 0x55303C55 else 0x55718A91
            var x = -18f
            while (x < w) {
                val bw = r.nextInt(34, 76).toFloat()
                val bh = r.nextInt(90, 205).toFloat()
                c.drawRect(x, horizon - bh, x + bw, horizon + 8f, p)
                x += bw + 9f
            }
            // Sidewalk edges and subtle paving joints give streets a readable scale.
            p.color = if (night) 0xFF59616A.toInt() else 0xFFB8B4A7.toInt()
            c.drawRect(0f, h * 0.865f, w.toFloat(), h * 0.885f, p)
            p.color = if (night) 0x66515A62 else 0x556F7777
            for (i in 0..8) {
                val y = h * (0.89f + i * 0.014f)
                c.drawLine(w * 0.08f, y, w * 0.92f, y, p)
            }
            // A few warm shopfront lights add detail without introducing text or clutter.
            p.color = if (night) 0xFFFFD78A.toInt() else 0x6689B6B2
            for (i in 0..4) {
                val x0 = w * (0.08f + i * 0.19f)
                c.drawRoundRect(RectF(x0, h * 0.57f, x0 + w * 0.075f, h * 0.64f), 5f, 5f, p)
            }
        } else if (nature) {
            // Layered field furrows and small shrubs make rural scenes less empty.
            p.color = if (night) 0x443A684E else 0x554B8654
            for (i in 0..8) {
                val y = h * (0.75f + i * 0.027f)
                c.drawLine(w * 0.04f, y, w * 0.96f, y + h * 0.018f, p)
            }
            p.color = if (night) 0xFF244638.toInt() else 0xFF47794A.toInt()
            for (i in 0..13) {
                val x0 = (i * 83f + 31f) % w
                val y0 = h * (0.77f + (i % 4) * 0.035f)
                c.drawCircle(x0, y0, 8f + (i % 3) * 3f, p)
            }
        }
        if (water) {
            // A soft shoreline and layered reflections distinguish river, lake and sea scenes.
            p.color = if (night) 0xFF263E48.toInt() else 0xFFB8A47A.toInt()
            c.drawRect(0f, h * 0.615f, w.toFloat(), h * 0.635f, p)
            p.color = if (night) 0x66D5E5F2 else 0x66F4F0D2
            for (i in 0..17) {
                val y = h * (0.65f + i * 0.018f)
                val x0 = (i * 59f) % w
                c.drawRoundRect(RectF(x0, y, (x0 + w * (0.10f + (i % 3) * 0.035f)).coerceAtMost(w.toFloat()), y + 3f), 2f, 2f, p)
            }
        }
    }

    private fun drawForeground(c: Canvas, p: Paint, w: Int, h: Int, city: Boolean, water: Boolean) {
        if (!water) {
            p.color = if (city) 0xFF34444B.toInt() else 0xFF294C3E.toInt()
            c.drawRect(0f, h * 0.88f, w.toFloat(), h.toFloat(), p)
        }
        if (city) {
            p.color = 0xFFB8A68A.toInt()
            val road = Path().apply { moveTo(w * 0.42f, h * 0.69f); lineTo(w * 0.58f, h * 0.69f); lineTo(w * 0.96f, h.toFloat()); lineTo(w * 0.04f, h.toFloat()); close() }
            c.drawPath(road, p)
            p.color = 0xFFFFE7B0.toInt()
            for (i in 0..4) c.drawRect(w * 0.495f, h * (0.76f + i * 0.055f), w * 0.505f, h * (0.78f + i * 0.055f), p)
        }
    }

    /**
     * Adds a clear focal subject when the English scene description mentions people.
     * The restrained silhouette style keeps rendering fast and fully offline.
     */
    // 60 named character presets selected automatically from each story seed.
    // 240+ automatically selectable character archetypes. The first 60 are named
    // story characters and roles; profession variants expand the pool to 240.
    private val characterArchetypes = listOf(
        "Aarav", "Maya", "Kabir", "Anaya", "Vihaan", "Meera", "Arjun", "Ishita", "Rehan", "Tara",
        "Dev", "Kiara", "Rohan", "Zoya", "Aditya", "Sana", "Ibrahim", "Diya", "Neel", "Aisha",
        "Farmer", "Teacher", "Doctor", "Nurse", "Chef", "Artist", "Engineer", "Builder", "Scientist", "Pilot",
        "Athlete", "Dancer", "Musician", "Photographer", "Explorer", "Gardener", "Shopkeeper", "Mechanic", "Firefighter", "Police Officer",
        "Grandfather", "Grandmother", "Father", "Mother", "Teenager", "Young Child", "Student", "Professor", "Businessperson", "Volunteer",
        "Traveler", "Rider", "Fisher", "Craftsperson", "Office Worker", "Delivery Rider", "Coach", "Veterinarian", "Astronaut", "Storyteller"
    ) + listOf(
        "Doctor", "Nurse", "Teacher", "Professor", "Farmer", "Chef", "Baker", "Engineer", "Architect", "Scientist",
        "Astronaut", "Pilot", "Driver", "Mechanic", "Builder", "Electrician", "Plumber", "Carpenter", "Artist", "Sculptor",
        "Painter", "Photographer", "Musician", "Singer", "Dancer", "Actor", "Writer", "Journalist", "Athlete", "Coach"
    ).flatMap { role ->
        listOf("Young $role", "Senior $role", "Urban $role", "Rural $role", "Field $role", "Expert $role")
    }

    private fun characterPalette(seed: Int): IntArray {
        val palettes = arrayOf(
            intArrayOf(0xFFB85F49.toInt(), 0xFFB87958.toInt(), 0xFF302522.toInt(), 0xFF273849.toInt(), 0xFF342C2B.toInt()),
            intArrayOf(0xFF426D91.toInt(), 0xFF8D5B43.toInt(), 0xFF211C1A.toInt(), 0xFF35414D.toInt(), 0xFF292522.toInt()),
            intArrayOf(0xFF6B8B55.toInt(), 0xFFD09A72.toInt(), 0xFF493326.toInt(), 0xFF4B4438.toInt(), 0xFF342B25.toInt()),
            intArrayOf(0xFF9A6B9B.toInt(), 0xFFA96F50.toInt(), 0xFF17191F.toInt(), 0xFF3D3448.toInt(), 0xFF29242B.toInt()),
            intArrayOf(0xFFCE8A45.toInt(), 0xFF9B6348.toInt(), 0xFF3B211C.toInt(), 0xFF344D43.toInt(), 0xFF292D35.toInt()),
            intArrayOf(0xFF477C78.toInt(), 0xFFC58D68.toInt(), 0xFF1E252D.toInt(), 0xFF57415A.toInt(), 0xFF29252B.toInt()),
            intArrayOf(0xFFB85F83.toInt(), 0xFFAA765A.toInt(), 0xFF29202C.toInt(), 0xFF3D526C.toInt(), 0xFF252B36.toInt()),
            intArrayOf(0xFF7B6CBA.toInt(), 0xFF8B5C45.toInt(), 0xFF29201C.toInt(), 0xFF526B8B.toInt(), 0xFF33303B.toInt())
        )
        return palettes[(seed and Int.MAX_VALUE) % palettes.size]
    }

    private fun drawStorySubjects(
        c: Canvas, p: Paint, prompt: String, w: Int, h: Int,
        night: Boolean, indoor: Boolean, city: Boolean, characterSeed: Int
    ) {
        val people = listOf("person", "people", "man", "woman", "boy", "girl", "child",
            "student", "teacher", "farmer", "worker", "family", "mother", "father",
            "friend", "traveler", "traveller", "character", "hero", "व्यक्ति", "लड़का",
            "लड़की", "महिला", "आदमी", "बच्चा", "परिवार", "दोस्त", "किसान", "शिक्षक",
            "बेटी", "बेटा", "माँ", "माता", "पिता").any(prompt::contains)
        if (!people) return

        val cx = if (city) w * 0.52f else w * 0.48f
        val ground = if (indoor) h * 0.88f else h * 0.91f
        val scale = if (indoor) 0.88f else 1f
        c.save()
        c.scale(1.16f, 1.16f, cx, ground)
        val head = 34f * scale
        val bodyTop = ground - 250f * scale
        val shoulder = bodyTop + 52f * scale

        val palette = characterPalette(characterSeed)

        // Soft ground shadow anchors the subject in the environment.
        p.color = 0x44000000
        c.drawOval(RectF(cx - 76f * scale, ground - 13f, cx + 76f * scale, ground + 8f), p)

        // Legs and shoes.
        p.color = palette[3]
        c.drawRoundRect(RectF(cx - 34f * scale, ground - 104f * scale, cx - 5f * scale, ground - 8f), 12f, 12f, p)
        c.drawRoundRect(RectF(cx + 5f * scale, ground - 104f * scale, cx + 34f * scale, ground - 8f), 12f, 12f, p)
        p.color = palette[4]
        c.drawRoundRect(RectF(cx - 43f * scale, ground - 17f, cx - 1f * scale, ground), 9f, 9f, p)
        c.drawRoundRect(RectF(cx + 1f * scale, ground - 17f, cx + 46f * scale, ground), 9f, 9f, p)

        // Clothing uses a warm/cool palette according to the scene lighting.
        p.color = palette[0]
        val torso = Path().apply {
            moveTo(cx - 48f * scale, shoulder)
            quadTo(cx, bodyTop + 24f * scale, cx + 48f * scale, shoulder)
            lineTo(cx + 37f * scale, ground - 92f * scale)
            lineTo(cx - 37f * scale, ground - 92f * scale)
            close()
        }
        c.drawPath(torso, p)

        // Arms rest naturally at the sides.
        p.color = palette[1]
        p.strokeWidth = 19f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx - 42f * scale, shoulder + 8f * scale, cx - 60f * scale, ground - 118f * scale, p)
        c.drawLine(cx + 42f * scale, shoulder + 8f * scale, cx + 60f * scale, ground - 118f * scale, p)

        // Head and hair silhouette.
        c.drawCircle(cx, bodyTop, head, p)
        p.color = palette[2]
        c.drawArc(RectF(cx - head - 3f, bodyTop - head - 5f, cx + head + 3f, bodyTop + head * 0.55f),
            180f, 180f, true, p)

        // Small facial features and garment details make the flat character easier to read.
        p.color = 0xFF2A211E.toInt()
        c.drawCircle(cx - 12f * scale, bodyTop + 2f * scale, 3.8f * scale, p)
        c.drawCircle(cx + 12f * scale, bodyTop + 2f * scale, 3.8f * scale, p)
        p.color = 0xFF704B3B.toInt()
        p.strokeWidth = 2.5f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx, bodyTop + 7f * scale, cx - 2f * scale, bodyTop + 14f * scale, p)
        c.drawLine(cx - 7f * scale, bodyTop + 20f * scale, cx + 7f * scale, bodyTop + 20f * scale, p)
        p.color = 0x55FFFFFF
        p.strokeWidth = 3f * scale
        c.drawLine(cx - 25f * scale, shoulder + 15f * scale, cx - 12f * scale, ground - 105f * scale, p)
        c.drawLine(cx + 25f * scale, shoulder + 15f * scale, cx + 12f * scale, ground - 105f * scale, p)
        c.restore()
    }


    /** Precompute wrist/object contact coordinates before video rendering. */
    fun prepareInteractionFrames(
        scene: Scene,
        actionId: Int,
        motionFrames: List<PreparedCharacterMotionFrame>,
        preparedPropAssets: List<PreparedPropAsset> = emptyList()
    ): List<PreparedInteractionFrame> {
        if (actionId !in setOf(8, 9, 13, 14, 15, 16, 19, 20, 22, 23, 24, 25, 26, 33, 34, 35, 36, 37, 42, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)) return emptyList()
        val objectText = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
        // Resolve the actual contact surface before broad object families.
        // Offsets are local to the illustrated prop origin and are persisted in
        // every interaction frame so rendering does not invent a new grip point.
        val grip = when {
            listOf("door knob", "doorknob", "दरवाज़े का हैंडल", "दरवाजे का हैंडल", "कुंडी").any(objectText::contains) -> 25f to -34f
            listOf("mug handle", "cup handle", "गिलास का हैंडल", "कप का हैंडल").any(objectText::contains) -> 29f to -20f
            listOf("bottle", "water bottle", "बोतल").any(objectText::contains) -> 12f to -48f
            listOf("pen", "pencil", "marker", "कलम", "पेंसिल").any(objectText::contains) -> 5f to -54f
            listOf("wrench", "spanner", "screwdriver", "पेचकस", "पाना").any(objectText::contains) -> 18f to -42f
            listOf("scissors", "कैंची").any(objectText::contains) -> 13f to -15f
            listOf("plate", "थाली", "प्लेट").any(objectText::contains) -> 31f to -8f
            listOf("suitcase handle", "bag handle", "अटैची का हैंडल", "बैग का हैंडल").any(objectText::contains) -> 0f to -48f
            listOf("bucket handle", "pail handle", "बाल्टी का हैंडल").any(objectText::contains) -> 0f to -34f
            listOf("rope", "रस्सी").any(objectText::contains) -> 0f to -8f
            listOf("ball", "football", "cricket ball", "गेंद", "बॉल").any(objectText::contains) -> 24f to 8f
            listOf("book", "किताब", "पुस्तक", "notebook").any(objectText::contains) -> 34f to -24f
            listOf("phone", "mobile", "मोबाइल", "फोन").any(objectText::contains) -> 12f to -30f
            listOf("cup", "glass", "tea", "coffee", "चाय", "गिलास").any(objectText::contains) -> 24f to -20f
            listOf("plant", "seed", "sapling", "पौधा", "बीज").any(objectText::contains) -> 0f to -30f
            listOf("paintbrush", "brush", "paint", "ब्रश", "कूची", "hammer", "हथौड़ा", "nail", "कील", "broom", "झाड़ू", "mop", "पोछा").any(objectText::contains) -> 22f to -62f
            listOf("camera", "कैमरा", "photo", "तस्वीर").any(objectText::contains) -> 22f to -12f
            listOf("basket", "टोकरी", "harvest", "सब्जी", "vegetable").any(objectText::contains) -> 12f to -30f
            listOf("box", "डिब्बा", "carton", "package").any(objectText::contains) -> 0f to -16f
            listOf("laptop", "computer", "keyboard", "कंप्यूटर", "लैपटॉप").any(objectText::contains) -> 32f to -28f
            else -> 42f to -62f
        }
        // Sprite alpha bounds are measured and persisted during preparation.
        // Convert the visible silhouette bounds into the sprite's baseline-local
        // coordinate system, then keep the chosen contact point on that silhouette.
        // Prefer the prepared sprite named in this scene's interaction text.
        // The first sprite may be an unrelated background prop in multi-prop scenes.
        val contactProp = preparedPropAssets.firstOrNull { asset ->
            objectText.contains(asset.assetId.lowercase())
        }
        val measuredBounds = contactProp?.let { asset ->
            val left = asset.boundsLeft * 256f - 51f
            val top = asset.boundsTop * 256f - 199f
            val right = asset.boundsRight * 256f - 51f
            val bottom = asset.boundsBottom * 256f - 199f
            if (right > left && bottom > top) floatArrayOf(left, top, right, bottom) else null
        }
        val resolvedGrip = measuredBounds?.let { bounds ->
            grip.first.coerceIn(bounds[0], bounds[2]) to
                grip.second.coerceIn(bounds[1], bounds[3])
        } ?: grip
        return (0..20).map { index ->
            val progress = index / 20f
            val anchor = interactionHandAnchor(scene, actionId, progress, centerBetweenHands = actionId in setOf(26, 70, 71, 72), preparedMotionFrames = motionFrames)
            val smooth = { value: Float ->
                val v = value.coerceIn(0f, 1f)
                v * v * (3f - 2f * v)
            }
            val attachment = when (actionId) {
                70 -> smooth((progress - 0.30f) / 0.22f)
                71 -> 1f - smooth((progress - 0.70f) / 0.20f)
                72, 73, 74, 25 -> smooth((progress - 0.08f) / 0.22f)
                else -> 1f
            }
            // Compile push/pull travel into the saved timeline; rendering only interpolates it.
            val propTravelX = when (actionId) {
                33 -> progress * 88f
                34 -> -progress * 88f
                else -> 0f
            }
            val pickup = smooth((progress - 0.30f) / 0.22f)
            val placement = smooth((progress - 0.70f) / 0.20f)
            val reach = smooth((progress - 0.08f) / 0.22f)
            val propRotation = when (actionId) {
                70 -> kotlin.math.sin(pickup * Math.PI).toFloat() * 7f
                71 -> kotlin.math.sin(placement * Math.PI).toFloat() * 6f
                73 -> -58f * smooth((progress - 0.28f) / 0.48f)
                else -> 0f
            } + if (actionId in setOf(70, 71, 72, 73, 74, 25))
                kotlin.math.sin((reach * Math.PI).toFloat()) * (1f - attachment) * 3f else 0f
            PreparedInteractionFrame(
                progress, anchor?.first ?: 0f, anchor?.second ?: 0f,
                resolvedGrip.first, resolvedGrip.second, attachment,
                propTravelX, 0f, propRotation
            )
        }
    }

    /** Draws scene-relevant objects with deterministic variation for each scene. */
    private fun drawSceneProps(c: Canvas, p: Paint, prompt: String, w: Int, h: Int, indoor: Boolean, sceneId: Int, t: Float, preparedPropIds: List<String> = emptyList(), preparedPropAssets: List<PreparedPropAsset> = emptyList(), preparedSpriteFrames: Map<String, List<Bitmap>> = emptyMap()) {
        val groups = listOf(
            "book" to listOf("book", "study", "school", "student", "library", "read"),
            "laptop" to listOf("laptop", "computer", "office", "work", "technology"),
            "phone" to listOf("phone", "mobile", "call", "message"),
            "bag" to listOf("bag", "backpack", "travel", "journey", "school"),
            "plant" to listOf("plant", "garden", "flower", "nature", "home"),
            "car" to listOf("car", "vehicle", "traffic", "road", "street"),
            "bicycle" to listOf("bicycle", "bike", "cycling", "cycle", "साइकिल", "साइकल"),
            "box" to listOf("box", "cardboard box", "carton", "package", "crate", "डिब्बा", "बक्सा", "कार्टन"),
            "boat" to listOf("boat", "ship", "sea", "ocean", "river", "lake"),
            "ball" to listOf("ball", "game", "football", "sports", "play"),
            "umbrella" to listOf("rain", "storm", "umbrella", "monsoon"),
            "cup" to listOf("tea", "coffee", "cup", "kitchen", "cafe"),
            "clock" to listOf("time", "clock", "deadline", "morning", "evening"),
            "house" to listOf("house", "home", "village", "family"),
            "sign" to listOf("market", "shop", "street", "city", "building"),
            "camera" to listOf("camera", "photo", "photographer", "film"),
            "microphone" to listOf("microphone", "sing", "music", "stage", "podcast"),
            "guitar" to listOf("guitar", "concert", "music", "musician"),
            "basket" to listOf("basket", "fruit", "vegetable", "market", "harvest"),
            "suitcase" to listOf("suitcase", "airport", "travel", "journey"),
            "motorcycle" to listOf("motorcycle", "motorbike", "rider"),
            "train" to listOf("train", "railway", "station"),
            "airplane" to listOf("airplane", "plane", "airport", "flight"),
            "sailboat" to listOf("sailing", "sailboat", "ocean", "voyage"),
            "fence" to listOf("farm", "field", "garden", "village"),
            "mailbox" to listOf("letter", "post", "mail", "home"),
            "toolbox" to listOf("repair", "mechanic", "workshop", "tools"),
            "medical" to listOf("doctor", "hospital", "clinic", "nurse"),
            "trophy" to listOf("winner", "champion", "success", "award"),
            "candle" to listOf("candle", "prayer", "festival", "celebration"),
            "backpack" to listOf("hiking", "school", "student", "adventure"),
            "binoculars" to listOf("wildlife", "bird", "explore", "adventure"),
            "bookstack" to listOf("library", "books", "knowledge", "education"),
            "stethoscope" to listOf("doctor", "medical", "health", "hospital"),
            "tractor" to listOf("tractor", "plough", "farm machine", "ट्रैक्टर", "हल"),
            "schooldesk" to listOf("classroom", "school desk", "student desk", "कक्षा", "स्कूल"),
            "blackboard" to listOf("blackboard", "chalkboard", "classroom", "श्यामपट्ट", "ब्लैकबोर्ड"),
            "hospitalbed" to listOf("hospital bed", "patient", "ward", "अस्पताल का बिस्तर"),
            "wateringcan" to listOf("watering can", "water the plant", "पानी का कैन", "पौधों में पानी"),
            "cricketbat" to listOf("cricket", "batting", "क्रिकेट", "बल्ला"),
            "lunchbox" to listOf("lunchbox", "tiffin", "टिफिन", "लंच बॉक्स"),
            "lantern" to listOf("lantern", "torch", "दीपक", "लालटेन"),
            "well" to listOf("well", "bucket from a well", "कुआँ", "कुआं"),
            "stove" to listOf("stove", "gas burner", "चूल्हा", "गैस"),
            "sofa" to listOf("sofa", "couch", "living room", "सोफा", "बैठक")
        )
        val random = Random(sceneId xor prompt.hashCode())
        val expandedMatches = expandedObjectCatalog.mapNotNull { entry ->
            val parts = entry.split('|')
            val keywords = parts.getOrNull(1).orEmpty().split(',')
            if (keywords.any { it.isNotBlank() && prompt.contains(it) }) parts.firstOrNull() else null
        }
        val candidates = (groups.filter { (_, words) -> words.any(prompt::contains) }.map { it.first } + expandedMatches).distinct()
        // Prioritize objects by where they are first mentioned in the story text.
        // The old catalogue-order take(3) could silently discard late entries such as bicycles.
        val selectedProps = if (preparedPropIds.isNotEmpty()) preparedPropIds.distinct().take(8) else candidates.sortedBy { prop ->
            val groupWords = groups.firstOrNull { it.first == prop }?.second.orEmpty()
            val catalogWords = expandedObjectCatalog.firstOrNull { it.startsWith("$prop|") }
                ?.split('|')?.getOrNull(1)?.split(',').orEmpty()
            (groupWords + catalogWords).mapNotNull { keyword ->
                prompt.indexOf(keyword.lowercase()).takeIf { it >= 0 }
            }.minOrNull() ?: Int.MAX_VALUE
        }.take(4).ifEmpty { listOf(if (indoor) "chair" else "tree") }
        val renderAssets = if (preparedPropAssets.isNotEmpty()) preparedPropAssets else selectedProps.mapIndexed { index, id ->
            PreparedPropAsset(id, if (index % 2 == 0) (48f + index * 20f) / 720f else (575f - index * 15f) / 720f,
                if (indoor) 0.88f else 0.91f, 0.96f, index * 1.37f + (sceneId % 7), "static_anchor")
        }
        renderAssets.forEachIndexed { index, asset ->
            val prop = asset.assetId
            val x = w * asset.anchorX
            // Layout and motion metadata are loaded from the locally prepared scene manifest.
            val groundY = h * asset.groundY
            val phase = t * (Math.PI * 2.0).toFloat() + asset.phaseOffset
            val bob = if (asset.motionType == "bounce_roll") kotlin.math.sin(phase) * 15f else 0f
            val sway = if (asset.motionType == "sway")
                kotlin.math.sin(phase * 0.7f) * 5f else 0f
            c.save()
            c.translate(x + sway, groundY + bob)
            c.rotate(if (prop == "ball") kotlin.math.sin(phase) * 18f else sway * 0.12f)
            c.scale(asset.scale, asset.scale)
            val savedFrames = preparedSpriteFrames[prop]
            if (!savedFrames.isNullOrEmpty()) {
                val frameIndex = (t.coerceIn(0f, 0.99999f) * savedFrames.size).toInt()
                    .coerceIn(0, savedFrames.lastIndex)
                // Sprite preparation used a 256px canvas with its object baseline at
                // x=51px, y=199px. Align that baseline to the saved scene anchor.
                c.drawBitmap(savedFrames[frameIndex], -51f, -199f, p)
                c.restore()
                return@forEachIndexed
            }
            if (prop !in listOf("ball", "boat", "sailboat")) {
                p.color = 0x44000000
                c.drawOval(RectF(-4f, -2f, 148f, 9f), p)
            }
            when (prop) {
                "book" -> { p.color = 0xFFB94F45.toInt(); c.drawRoundRect(RectF(0f,-95f,86f,0f),6f,6f,p); p.color=0xFFFFE5B5.toInt(); c.drawRect(8f,-87f,78f,-8f,p); p.color=0xFF76523A.toInt(); c.drawLine(43f,-85f,43f,-10f,p) }
                "laptop" -> { p.color=0xFF394B5B.toInt(); c.drawRoundRect(RectF(0f,-82f,112f,-8f),7f,7f,p); p.color=0xFF8CCBD2.toInt(); c.drawRoundRect(RectF(8f,-74f,104f,-18f),4f,4f,p) }
                "phone" -> { p.color=0xFF252B35.toInt(); c.drawRoundRect(RectF(0f,-105f,52f,0f),9f,9f,p); p.color=0xFF79C9D8.toInt(); c.drawRoundRect(RectF(5f,-96f,47f,-12f),4f,4f,p) }
                "bag" -> { p.color=0xFFB66A3D.toInt(); c.drawRoundRect(RectF(0f,-92f,78f,0f),18f,18f,p); p.color=0xFF704735.toInt(); c.drawRoundRect(RectF(17f,-110f,61f,-74f),12f,12f,p) }
                "plant","tree","flower" -> { p.color=0xFF76533B.toInt(); c.drawRect(34f,-48f,45f,0f,p); p.color=if(prop=="flower") 0xFFE7A0B2.toInt() else 0xFF43845B.toInt(); c.drawCircle(39f,-72f,34f,p); c.drawCircle(15f,-54f,22f,p); c.drawCircle(64f,-53f,22f,p) }
                "car" -> { p.color=0xFFCB5B48.toInt(); c.drawRoundRect(RectF(0f,-54f,130f,-12f),12f,12f,p); c.drawRect(28f,-78f,98f,-48f,p); p.color=0xFF252A30.toInt(); c.drawCircle(28f,-8f,13f,p); c.drawCircle(103f,-8f,13f,p) }
                "bicycle" -> {
                    val pedal = kotlin.math.sin(phase * 2f) * 7f
                    p.color=0xFF252A30.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=5f
                    c.drawCircle(24f,-27f,27f,p); c.drawCircle(112f,-27f,27f,p)
                    p.color=0xFF3D647B.toInt(); p.strokeWidth=6f
                    c.drawLine(24f,-27f,62f,-27f,p); c.drawLine(62f,-27f,48f,-68f,p)
                    c.drawLine(48f,-68f,112f,-27f,p); c.drawLine(24f,-27f,48f,-68f,p)
                    c.drawLine(48f,-68f,62f,-27f,p); c.drawLine(62f,-27f,112f,-27f,p)
                    c.drawLine(48f,-68f,34f,-78f,p); c.drawLine(26f,-78f,43f,-78f,p)
                    c.drawLine(112f,-27f,105f,-72f,p); c.drawLine(96f,-72f,116f,-72f,p)
                    c.drawLine(62f,-27f,62f+pedal,-12f,p); c.drawLine(62f,-27f,62f-pedal,-42f,p)
                    p.style=Paint.Style.FILL; p.color=0xFF252A30.toInt()
                    c.drawCircle(62f,-27f,7f,p); c.drawCircle(24f,-27f,3f,p); c.drawCircle(112f,-27f,3f,p)
                }
                "box" -> {
                    p.color=0xFFB9824F.toInt(); c.drawRoundRect(RectF(0f,-78f,92f,0f),5f,5f,p)
                    p.color=0xFF805638.toInt(); c.drawRect(42f,-78f,50f,0f,p)
                    c.drawLine(0f,-40f,92f,-40f,p); c.drawLine(46f,-78f,46f,-40f,p)
                    p.color=0xFFD9AD78.toInt(); c.drawLine(8f,-70f,38f,-70f,p)
                }
                "boat" -> { p.color=0xFF8E5140.toInt(); val path=Path().apply { moveTo(0f,-22f); lineTo(112f,-22f); lineTo(88f,8f); lineTo(22f,8f); close() }; c.drawPath(path,p); p.color=0xFFFFE5B5.toInt(); c.drawRect(52f,-104f,57f,-24f,p) }
                "ball" -> { p.color=0xFFE8A83E.toInt(); c.drawCircle(40f,-38f,38f,p); p.color=0xFF694B3C.toInt(); p.style=Paint.Style.STROKE; c.drawCircle(40f,-38f,38f,p); p.style=Paint.Style.FILL }
                "umbrella" -> { p.color=0xFF527DA8.toInt(); c.drawArc(RectF(0f,-100f,112f,12f),180f,180f,true,p); p.color=0xFF4C4B4A.toInt(); p.strokeWidth=5f; c.drawLine(56f,-44f,56f,12f,p) }
                "cup" -> { p.color=0xFFE8D4B4.toInt(); c.drawRoundRect(RectF(0f,-65f,58f,0f),8f,8f,p); p.color=0xFF76533B.toInt(); c.drawCircle(58f,-36f,16f,p) }
                "clock" -> { p.color=0xFFFFE9B8.toInt(); c.drawCircle(46f,-48f,43f,p); p.color=0xFF51483E.toInt(); p.strokeWidth=4f; c.drawLine(46f,-48f,46f,-78f,p); c.drawLine(46f,-48f,68f,-35f,p) }
                "house" -> { p.color=0xFFE0B887.toInt(); c.drawRect(0f,-82f,100f,0f,p); p.color=0xFF9B5145.toInt(); val roof=Path().apply { moveTo(-12f,-82f); lineTo(50f,-132f); lineTo(112f,-82f); close() }; c.drawPath(roof,p) }
                "lamp" -> { p.color=0xFF6B5140.toInt(); c.drawRect(40f,-88f,47f,0f,p); p.color=0xFFFFD27A.toInt(); val shade=Path().apply { moveTo(12f,-90f); lineTo(75f,-90f); lineTo(62f,-130f); lineTo(25f,-130f); close() }; c.drawPath(shade,p) }
                "chair" -> { p.color=0xFF93613F.toInt(); c.drawRect(0f,-90f,78f,-80f,p); c.drawRect(0f,-145f,12f,-82f,p); c.drawRect(8f,-10f,18f,0f,p); c.drawRect(62f,-10f,72f,0f,p) }
                "sign" -> { p.color=0xFF8C5D3E.toInt(); c.drawRect(40f,-90f,48f,0f,p); p.color=0xFFE9C77D.toInt(); c.drawRoundRect(RectF(0f,-125f,92f,-78f),6f,6f,p) }
                "camera" -> { p.color=0xFF343A43.toInt(); c.drawRoundRect(RectF(0f,-70f,92f,-8f),10f,10f,p); p.color=0xFF8BC6D2.toInt(); c.drawCircle(46f,-39f,20f,p); p.color=0xFF20252B.toInt(); c.drawCircle(46f,-39f,10f,p) }
                "microphone" -> { p.color=0xFF353943.toInt(); c.drawRoundRect(RectF(28f,-112f,62f,-38f),16f,16f,p); p.strokeWidth=6f; c.drawArc(RectF(12f,-92f,78f,-15f),0f,180f,false,p); c.drawLine(45f,-15f,45f,8f,p) }
                "guitar" -> { p.color=0xFFB87843.toInt(); c.drawOval(RectF(8f,-72f,78f,-5f),p); c.drawCircle(44f,-40f,12f,p); c.drawRoundRect(RectF(48f,-110f,112f,-82f),8f,8f,p) }
                "basket" -> { p.color=0xFFB47A43.toInt(); c.drawArc(RectF(0f,-110f,100f,-5f),180f,180f,false,p); c.drawRect(4f,-62f,96f,0f,p); p.color=0xFFDAA34F.toInt(); c.drawCircle(28f,-72f,17f,p); c.drawCircle(62f,-78f,18f,p) }
                "suitcase","backpack" -> { p.color=0xFF526A83.toInt(); c.drawRoundRect(RectF(0f,-100f,82f,0f),12f,12f,p); p.color=0xFFB6C2C9.toInt(); c.drawRoundRect(RectF(24f,-116f,58f,-96f),7f,7f,p) }
                "motorcycle","train","airplane" -> { p.color=0xFF536C7C.toInt(); c.drawRoundRect(RectF(0f,-56f,138f,-18f),12f,12f,p); p.color=0xFF252A30.toInt(); c.drawCircle(28f,-10f,14f,p); c.drawCircle(110f,-10f,14f,p); if(prop=="airplane"){ p.color=0xFFB8C9D0.toInt(); c.drawRect(48f,-94f,90f,-48f,p) } }
                "sailboat" -> { p.color=0xFF8E5140.toInt(); val hull=Path().apply { moveTo(0f,-22f); lineTo(120f,-22f); lineTo(94f,8f); lineTo(24f,8f); close() }; c.drawPath(hull,p); p.color=0xFFFFE8B8.toInt(); val sail=Path().apply { moveTo(54f,-28f); lineTo(54f,-132f); lineTo(112f,-34f); close() }; c.drawPath(sail,p) }
                "fence" -> { p.color=0xFF93613F.toInt(); for(i in 0..3) c.drawRect(i*27f,-92f,i*27f+10f,0f,p); c.drawRect(0f,-72f,100f,-60f,p) }
                "mailbox" -> { p.color=0xFF527DA8.toInt(); c.drawRoundRect(RectF(0f,-90f,78f,-35f),18f,18f,p); c.drawRect(34f,-35f,42f,0f,p) }
                "toolbox" -> { p.color=0xFFCB5B48.toInt(); c.drawRoundRect(RectF(0f,-70f,102f,0f),8f,8f,p); p.color=0xFF444B55.toInt(); c.drawRect(34f,-84f,68f,-68f,p) }
                "medical","stethoscope" -> { p.color=0xFFE9E9E2.toInt(); c.drawRoundRect(RectF(0f,-100f,78f,0f),12f,12f,p); p.color=0xFFCE5B58.toInt(); c.drawRect(31f,-78f,47f,-22f,p); c.drawRect(11f,-58f,67f,-42f,p) }
                "trophy" -> { p.color=0xFFFFC84D.toInt(); c.drawRoundRect(RectF(18f,-105f,78f,-36f),8f,8f,p); c.drawRect(39f,-36f,57f,-8f,p); c.drawRect(22f,-8f,74f,0f,p) }
                "candle" -> { p.color=0xFFFFE6B0.toInt(); c.drawRoundRect(RectF(20f,-68f,58f,0f),6f,6f,p); p.color=0xFFFFB84D.toInt(); c.drawOval(RectF(28f,-94f,50f,-62f),p) }
                "binoculars" -> { p.color=0xFF4C5964.toInt(); c.drawRoundRect(RectF(0f,-76f,94f,-24f),14f,14f,p); p.color=0xFF87B8C4.toInt(); c.drawCircle(24f,-50f,18f,p); c.drawCircle(70f,-50f,18f,p) }
                "bookstack" -> { p.color=0xFFB94F45.toInt(); c.drawRect(0f,-30f,100f,-8f,p); p.color=0xFF527DA8.toInt(); c.drawRect(12f,-58f,108f,-34f,p); p.color=0xFF6B8B55.toInt(); c.drawRect(-4f,-84f,88f,-62f,p) }
                "tractor" -> { p.color=0xFF4D8B50.toInt(); c.drawRoundRect(RectF(0f,-72f,128f,-20f),10f,10f,p); p.color=0xFF303943.toInt(); c.drawCircle(28f,-12f,22f,p); c.drawCircle(104f,-12f,15f,p); p.color=0xFFB9D0D4.toInt(); c.drawRect(60f,-105f,105f,-70f,p) }
                "schooldesk" -> { p.color=0xFF9A6845.toInt(); c.drawRoundRect(RectF(0f,-82f,112f,-66f),5f,5f,p); c.drawRect(10f,-66f,18f,0f,p); c.drawRect(94f,-66f,102f,0f,p); p.color=0xFFB9D3D5.toInt(); c.drawRoundRect(RectF(12f,-110f,100f,-84f),4f,4f,p) }
                "blackboard" -> { p.color=0xFF344D45.toInt(); c.drawRoundRect(RectF(0f,-130f,136f,-42f),5f,5f,p); p.color=0xFFEFE7CF.toInt(); c.drawLine(18f,-105f,110f,-105f,p); c.drawLine(18f,-82f,92f,-82f,p); c.drawLine(18f,-60f,120f,-60f,p) }
                "hospitalbed" -> { p.color=0xFFE9EDEB.toInt(); c.drawRoundRect(RectF(0f,-72f,150f,-38f),10f,10f,p); c.drawRect(8f,-38f,16f,0f,p); c.drawRect(132f,-38f,140f,0f,p); p.color=0xFF8DB8C2.toInt(); c.drawRoundRect(RectF(8f,-98f,52f,-72f),8f,8f,p) }
                "wateringcan" -> { p.color=0xFF6B9DA4.toInt(); c.drawRoundRect(RectF(0f,-66f,72f,-8f),12f,12f,p); c.drawRoundRect(RectF(54f,-84f,68f,-62f),7f,7f,p); p.color=0xFF527B83.toInt(); c.drawLine(68f,-48f,110f,-70f,p) }
                "cricketbat" -> { p.color=0xFFB98A52.toInt(); c.save(); c.rotate(-24f,45f,-48f); c.drawRoundRect(RectF(25f,-112f,65f,-22f),12f,12f,p); c.drawRect(38f,-22f,52f,0f,p); c.restore() }
                "lunchbox" -> { p.color=0xFFE28A55.toInt(); c.drawRoundRect(RectF(0f,-72f,92f,-8f),10f,10f,p); p.color=0xFFFFD68A.toInt(); c.drawRoundRect(RectF(8f,-82f,84f,-62f),7f,7f,p) }
                "lantern" -> { p.color=0xFF53616A.toInt(); c.drawRoundRect(RectF(14f,-88f,72f,-10f),9f,9f,p); p.color=0xFFFFC96B.toInt(); c.drawRoundRect(RectF(24f,-72f,62f,-24f),5f,5f,p); p.color=0xFF53616A.toInt(); c.drawArc(RectF(22f,-112f,64f,-70f),180f,180f,false,p) }
                "well" -> { p.color=0xFF9B795C.toInt(); c.drawRoundRect(RectF(0f,-52f,112f,0f),12f,12f,p); p.color=0xFF4D8190.toInt(); c.drawOval(RectF(12f,-56f,100f,-28f),p); p.color=0xFF76533B.toInt(); c.drawRect(48f,-126f,55f,-52f,p); c.drawLine(30f,-126f,82f,-126f,p) }
                "stove" -> { p.color=0xFF59636B.toInt(); c.drawRoundRect(RectF(0f,-78f,112f,0f),8f,8f,p); p.color=0xFF272F36.toInt(); c.drawCircle(32f,-78f,19f,p); c.drawCircle(80f,-78f,19f,p) }
                "sofa" -> { p.color=0xFF9B6C62.toInt(); c.drawRoundRect(RectF(0f,-78f,142f,-18f),16f,16f,p); c.drawRoundRect(RectF(-10f,-112f,18f,-18f),10f,10f,p); c.drawRoundRect(RectF(124f,-112f,152f,-18f),10f,10f,p); c.drawRect(12f,-18f,22f,0f,p); c.drawRect(118f,-18f,128f,0f,p) }
                else -> drawExpandedProp(c, p, prop)
            }
            c.restore()
        }
    }


    private fun drawInteractionReachArm(
        c: Canvas, p: Paint, prompt: String, action: Int, explicitObjects: String, cx: Float, ground: Float,
        bodyTop: Float, shoulderY: Float, hip: Float, scale: Float, palette: IntArray
    ) {
        if (action !in setOf(13, 14, 15, 16, 17, 19, 20, 22, 23, 24, 25, 26, 33, 34, 35, 36, 37, 42, 48, 49, 50, 51, 52, 65, 66, 67, 68, 69, 70, 71, 72, 73, 74)) return
        val datasetObjects = DatasetMotionLibrary.profileFor(action)?.objectHints?.joinToString(" ").orEmpty()
        val text = (prompt + " " + datasetObjects).lowercase()
        val kind = when {
            listOf("ball", "football", "cricket ball", "गेंद", "बॉल").any(text::contains) -> 1
            listOf("book", "किताब", "पुस्तक", "notebook").any(text::contains) -> 2
            listOf("phone", "mobile", "मोबाइल", "फोन").any(text::contains) -> 3
            listOf("cup", "glass", "tea", "coffee", "bottle", "jug", "whisk", "bowl", "spoon", "चाय", "गिलास", "बोतल", "कटोरा", "चम्मच").any(text::contains) -> 4
            listOf("plant", "seed", "sapling", "पौधा", "बीज").any(text::contains) -> 5
            listOf("paintbrush", "brush", "paint", "ब्रश", "कूची").any(text::contains) -> 6
            listOf("hammer", "हथौड़ा", "nail", "कील", "knife", "saw", "screwdriver", "wood", "चाकू", "आरी", "पेचकस", "लकड़ी").any(text::contains) -> 7
            listOf("broom", "झाड़ू", "mop", "पोछा", "sponge", "cloth", "कपड़ा", "स्पंज").any(text::contains) -> 8
            listOf("camera", "कैमरा", "photo", "तस्वीर").any(text::contains) -> 9
            listOf("basket", "टोकरी", "harvest", "सब्जी", "vegetable").any(text::contains) -> 10
            listOf("box", "डिब्बा", "carton", "package").any(text::contains) -> 11
            listOf("laptop", "computer", "keyboard", "कंप्यूटर", "लैपटॉप").any(text::contains) -> 12
            else -> 0
        }
        val hasCatalogObject = expandedObjectCatalog.any { entry ->
            val parts = entry.split('|')
            val keywords = parts.getOrNull(1).orEmpty().split(',')
            explicitObjects.split(',').any { named -> keywords.any { key -> key.isNotBlank() && named.contains(key, ignoreCase = true) } }
        }
        if (kind == 0 && !hasCatalogObject) return
        val handX = cx + when (kind) { 2 -> 12f; 3, 9 -> 38f; 4 -> 26f; 1 -> 104f; 6 -> 112f; 7, 8, 5 -> 72f; else -> 80f } * scale
        val handY = when (kind) {
            3, 9 -> bodyTop + 4f * scale
            4 -> bodyTop + 36f * scale
            2 -> shoulderY + 62f * scale
            1 -> shoulderY + 34f * scale
            5 -> hip + 12f * scale
            6 -> bodyTop + 22f * scale
            7, 12 -> shoulderY + 40f * scale
            8 -> hip + 18f * scale
            10, 11 -> hip - 20f * scale
            else -> shoulderY + 40f * scale
        }
        val elbowX = cx + 38f * scale
        val elbowY = shoulderY + (handY - shoulderY) * .55f
        p.color = palette[1]
        p.strokeWidth = 18f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx + 44f * scale, shoulderY, elbowX, elbowY, p)
        c.drawLine(elbowX, elbowY, handX, handY, p)
        c.drawCircle(handX, handY, 10f * scale, p)
    }

    /** Shared right-hand contact anchor in scene coordinates; mirrors the actor pose transform. */
    private fun samplePreparedJoints(frames: List<PreparedCharacterJointFrame>, progress: Float): PreparedCharacterJointFrame? {
        if (frames.isEmpty()) return null
        val upperIndex = frames.indexOfFirst { it.progress >= progress }.let { if (it < 0) frames.lastIndex else it }
        val lower = frames[(upperIndex - 1).coerceAtLeast(0)]
        val upper = frames[upperIndex]
        val amount = ((progress - lower.progress) / (upper.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        fun mix(a: Float, b: Float) = a + (b - a) * amount
        return PreparedCharacterJointFrame(
            progress = progress,
            leftKneeX = mix(lower.leftKneeX, upper.leftKneeX),
            leftKneeY = mix(lower.leftKneeY, upper.leftKneeY),
            rightKneeX = mix(lower.rightKneeX, upper.rightKneeX),
            rightKneeY = mix(lower.rightKneeY, upper.rightKneeY),
            leftAnkleX = mix(lower.leftAnkleX, upper.leftAnkleX),
            leftAnkleY = mix(lower.leftAnkleY, upper.leftAnkleY),
            rightAnkleX = mix(lower.rightAnkleX, upper.rightAnkleX),
            rightAnkleY = mix(lower.rightAnkleY, upper.rightAnkleY),
            leftElbowX = mix(lower.leftElbowX, upper.leftElbowX),
            leftElbowY = mix(lower.leftElbowY, upper.leftElbowY),
            rightElbowX = mix(lower.rightElbowX, upper.rightElbowX),
            rightElbowY = mix(lower.rightElbowY, upper.rightElbowY),
            leftWristX = mix(lower.leftWristX, upper.leftWristX),
            leftWristY = mix(lower.leftWristY, upper.leftWristY),
            rightWristX = mix(lower.rightWristX, upper.rightWristX),
            rightWristY = mix(lower.rightWristY, upper.rightWristY),
            leftGrip = mix(lower.leftGrip, upper.leftGrip),
            rightGrip = mix(lower.rightGrip, upper.rightGrip),
            leftFingerSpread = mix(lower.leftFingerSpread, upper.leftFingerSpread),
            rightFingerSpread = mix(lower.rightFingerSpread, upper.rightFingerSpread),
            leftThumbReach = mix(lower.leftThumbReach, upper.leftThumbReach),
            rightThumbReach = mix(lower.rightThumbReach, upper.rightThumbReach),
            leftIndexTipX = mix(lower.leftIndexTipX, upper.leftIndexTipX),
            leftIndexTipY = mix(lower.leftIndexTipY, upper.leftIndexTipY),
            rightIndexTipX = mix(lower.rightIndexTipX, upper.rightIndexTipX),
            rightIndexTipY = mix(lower.rightIndexTipY, upper.rightIndexTipY),
            leftThumbTipX = mix(lower.leftThumbTipX, upper.leftThumbTipX),
            leftThumbTipY = mix(lower.leftThumbTipY, upper.leftThumbTipY),
            rightThumbTipX = mix(lower.rightThumbTipX, upper.rightThumbTipX),
            rightThumbTipY = mix(lower.rightThumbTipY, upper.rightThumbTipY)
        )
    }

    private fun samplePreparedMotion(
        live: ProceduralMotionEngine.MotionFrame,
        frames: List<PreparedCharacterMotionFrame>,
        progress: Float,
        scale: Float
    ): ProceduralMotionEngine.MotionFrame {
        if (frames.isEmpty()) return live
        val upperIndex = frames.indexOfFirst { it.progress >= progress }.let { if (it < 0) frames.lastIndex else it }
        val lower = frames[(upperIndex - 1).coerceAtLeast(0)]
        val upper = frames[upperIndex]
        val amount = ((progress - lower.progress) / (upper.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        fun mix(a: Float, b: Float) = a + (b - a) * amount
        return live.copy(
            rootX = mix(lower.rootX, upper.rootX) * scale,
            rootY = mix(lower.rootY, upper.rootY) * scale,
            torsoLean = mix(lower.torsoLean, upper.torsoLean) * scale,
            bodyBob = mix(lower.bodyBob, upper.bodyBob) * scale,
            stride = mix(lower.stride, upper.stride) * scale,
            workBend = mix(lower.workBend, upper.workBend) * scale,
            armReach = mix(lower.armReach, upper.armReach) * scale,
            armLift = mix(lower.armLift, upper.armLift) * scale,
            alternating = mix(lower.alternating, upper.alternating),
            footLift = mix(lower.footLift, upper.footLift) * scale,
            leftFootOffset = mix(lower.leftFootOffset, upper.leftFootOffset) * scale,
            rightFootOffset = mix(lower.rightFootOffset, upper.rightFootOffset) * scale,
            leftFootLift = mix(lower.leftFootLift, upper.leftFootLift) * scale,
            rightFootLift = mix(lower.rightFootLift, upper.rightFootLift) * scale
        )
    }

    private fun interactionHandAnchor(scene: Scene, action: Int, t: Float, centerBetweenHands: Boolean = false, preparedMotionFrames: List<PreparedCharacterMotionFrame> = emptyList()): Pair<Float, Float>? {
        if (action !in setOf(8, 9, 13, 14, 15, 16, 19, 20, 22, 23, 24, 25, 26, 33, 34, 35, 36, 37, 42, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)) return null
        val prompt = (scene.visualPrompt + " " + scene.narration + " " + scene.environmentDescription).lowercase()
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "stage", "concert", "music venue", "studio", "कमरा", "घर", "रसोई", "मंच").any(prompt::contains)
        val city = listOf("city", "town", "street", "market", "शहर", "सड़क", "बाजार").any(prompt::contains)
        val compositionSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
        val composition = Math.floorMod(compositionSeed, 5)
        val centerRatio = floatArrayOf(0.44f, 0.50f, 0.56f, 0.41f, 0.59f)[composition]
        val cx = 720f * centerRatio + if (city) 12f else 0f
        val ground = if (indoor) 1280f * 0.88f else 1280f * 0.91f
        val scale = (if (indoor) .88f else 1f) * floatArrayOf(0.94f, 1.00f, 1.07f, 1.03f, 1.03f)[composition]
        val liveMotion = ProceduralMotionEngine.evaluate(action, t, scale)
        val motion = samplePreparedMotion(liveMotion, preparedMotionFrames, t, scale)
        val hip = ground - 92f * scale
        val bodyTop = hip - 158f * scale
        val shoulderY = bodyTop + 52f * scale
        val wave = motion.alternating
        val handY = when (action) {
            13 -> shoulderY + 62f * scale
            14 -> bodyTop + 4f * scale
            15 -> hip - 30f * scale + motion.armLift * 0.18f
            16 -> hip - 8f * scale + motion.armLift * 0.12f
            19 -> bodyTop + 22f * scale + motion.armLift * 0.12f
            20 -> hip + 18f * scale - wave * 8f * scale
            22 -> hip - 28f * scale + wave * 6f * scale
            23 -> bodyTop + 10f * scale
            24 -> hip - 32f * scale + wave * 5f * scale
            25 -> bodyTop + 36f * scale
            26 -> hip - 20f * scale
            33, 34 -> hip - 20f * scale
            35, 36, 37 -> shoulderY + 34f * scale
            70 -> {
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (ground - 36f * scale) + ((hip - 42f * scale) - (ground - 36f * scale)) * eased
            }
            71 -> {
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (hip - 42f * scale) + ((ground - 36f * scale) - (hip - 42f * scale)) * eased
            }
            72 -> hip - 24f * scale
            73 -> shoulderY + 42f * scale + motion.armLift * 0.08f
            74 -> hip - 42f * scale + kotlin.math.sin(t * 4f) * 12f * scale
            else -> shoulderY + 40f * scale
        }
        val handX = if (centerBetweenHands) cx else cx + when (action) {
            14 -> 40f; 15 -> 72f; 16 -> 68f; 19 -> 112f; 20 -> 78f
            22 -> 66f; 23 -> 34f; 24 -> 82f; 25 -> 26f; 26 -> 48f
            70 -> 46f; 71 -> 82f; 72 -> 56f; 73 -> 90f; 74 -> 86f
            33, 34 -> 80f; 35, 36, 37 -> 104f
            else -> 62f
        } * scale
        // Mirror the actor's exact transform order: upper-body lean around
        // the hips, shot zoom around the ground anchor, then root translation.
        // This prevents props from floating away from the wrist during a bend.
        val leanAngle = (motion.torsoLean * 0.16f).coerceIn(-2.5f, 2.5f)
        val radians = Math.toRadians(leanAngle.toDouble())
        val cosA = kotlin.math.cos(radians).toFloat()
        val sinA = kotlin.math.sin(radians).toFloat()
        val dx = handX - cx
        val dy = handY - hip
        val leanedX = cx + dx * cosA - dy * sinA
        val leanedY = hip + dx * sinA + dy * cosA
        val subjectZoom = floatArrayOf(1.02f, 1.10f, 1.16f, 1.06f, 1.12f)[composition]
        val transformedX = cx + (leanedX - cx) * subjectZoom + motion.rootX
        val transformedY = ground + (leanedY - ground) * subjectZoom + motion.rootY
        return transformedX to transformedY
    }

    /** Draw a concrete object named by the current story beat beside the actor. */
    private fun drawNarratedInteractionObject(c: Canvas, p: Paint, scene: Scene, action: Int, t: Float, preparedInteractionFrames: List<PreparedInteractionFrame> = emptyList()) {
        val datasetObjects = DatasetMotionLibrary.profileFor(action)?.objectHints?.joinToString(" ").orEmpty()
        val text = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ") + " " + datasetObjects).lowercase()
        val kind = when {
            listOf("ball", "football", "cricket ball", "गेंद", "बॉल").any(text::contains) -> 1
            listOf("book", "किताब", "पुस्तक", "notebook").any(text::contains) -> 2
            listOf("phone", "mobile", "मोबाइल", "फोन").any(text::contains) -> 3
            listOf("cup", "glass", "tea", "coffee", "चाय", "गिलास").any(text::contains) -> 4
            listOf("plant", "seed", "sapling", "पौधा", "बीज").any(text::contains) -> 5
            listOf("paintbrush", "brush", "paint", "ब्रश", "कूची").any(text::contains) -> 6
            listOf("hammer", "हथौड़ा", "nail", "कील").any(text::contains) -> 7
            listOf("broom", "झाड़ू", "mop", "पोछा").any(text::contains) -> 8
            listOf("camera", "कैमरा", "photo", "तस्वीर").any(text::contains) -> 9
            listOf("basket", "टोकरी", "harvest", "सब्जी", "vegetable").any(text::contains) -> 10
            listOf("box", "डिब्बा", "carton", "package").any(text::contains) -> 11
            listOf("laptop", "computer", "keyboard", "कंप्यूटर", "लैपटॉप").any(text::contains) -> 12
            else -> 0
        }
        val explicitObjects = scene.objectDescriptions.map { it.lowercase() }
        // Search structured object labels first, then the actual narrated/action
        // text. Previously only objectDescriptions were checked, so an object
        // clearly named in narration (e.g. wrench, kettle, shoes) could be absent.
        fun mentionsObject(source: String, keyword: String): Boolean {
            val key = keyword.trim().lowercase()
            if (key.isEmpty()) return false
            return if (key.any { it in 'a'..'z' }) {
                Regex("(?<![a-z])${Regex.escape(key)}(?![a-z])").containsMatchIn(source)
            } else {
                source.contains(key)
            }
        }
        fun findExpandedProp(sources: List<String>): String? =
            expandedObjectCatalog.firstOrNull { entry ->
                val parts = entry.split('|')
                val keywords = parts.getOrNull(1).orEmpty().split(',')
                sources.any { source -> keywords.any { key -> mentionsObject(source, key) } }
            }?.substringBefore('|')
        val storySources = listOf(
            scene.actionDescription.lowercase(),
            scene.visualPrompt.lowercase(),
            scene.narration.lowercase()
        )
        val expandedProp = findExpandedProp(explicitObjects)
            ?: findExpandedProp(storySources)
        if (kind == 0 && expandedProp == null) return
        val phase = t * (Math.PI * 2.0).toFloat()
        val city = listOf("city", "town", "street", "market", "शहर", "सड़क", "बाजार").any(text::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "कमरा", "घर", "रसोई").any(text::contains)
        val compositionSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
        val composition = Math.floorMod(compositionSeed, 5)
        val centerRatio = floatArrayOf(0.44f, 0.50f, 0.56f, 0.41f, 0.59f)[composition]
        val cx = 720f * centerRatio + if (city) 12f else 0f
        val ground = if (indoor) 1280f * .88f else 1280f * .91f
        val ballPath = kind == 1 && action in setOf(35, 36, 37)
        val ballProgress = t.coerceIn(0f, 1f)
        val legacyX = cx + when {
            ballPath && action == 35 -> 82f + ballProgress * 185f
            ballPath && action == 36 -> 205f - ballProgress * 185f
            ballPath && action == 37 -> 92f + ballProgress * 210f
            else -> when (kind) {
                3, 9 -> 38f; 4 -> 26f; 2 -> 12f; 1 -> 104f
                6 -> 112f; 7, 8, 5 -> 72f; else -> 48f
            }
        }
        val twoHandedHold = action in setOf(26, 70, 71, 72)
        val preparedContactSample = if (preparedInteractionFrames.isEmpty()) null else {
            val upper = preparedInteractionFrames.indexOfFirst { it.progress >= t }
                .let { if (it < 0) preparedInteractionFrames.lastIndex else it }
            val lower = preparedInteractionFrames[(upper - 1).coerceAtLeast(0)]
            val next = preparedInteractionFrames[upper]
            val blend = ((t - lower.progress) /
                (next.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
            fun mix(a: Float, b: Float): Float = a + (b - a) * blend
            Triple(
                mix(lower.handX, next.handX) to mix(lower.handY, next.handY),
                mix(lower.gripOffsetX, next.gripOffsetX),
                mix(lower.gripOffsetY, next.gripOffsetY)
            )
        }
        val preparedAttachmentWeight = if (preparedInteractionFrames.isEmpty()) null else {
            val upper = preparedInteractionFrames.indexOfFirst { it.progress >= t }
                .let { if (it < 0) preparedInteractionFrames.lastIndex else it }
            val lower = preparedInteractionFrames[(upper - 1).coerceAtLeast(0)]
            val next = preparedInteractionFrames[upper]
            val blend = ((t - lower.progress) /
                (next.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
            lower.attachmentWeight + (next.attachmentWeight - lower.attachmentWeight) * blend
        }
        val preparedPropTravel = if (preparedInteractionFrames.isEmpty()) null else {
            val upper = preparedInteractionFrames.indexOfFirst { it.progress >= t }
                .let { if (it < 0) preparedInteractionFrames.lastIndex else it }
            val lower = preparedInteractionFrames[(upper - 1).coerceAtLeast(0)]
            val next = preparedInteractionFrames[upper]
            val blend = ((t - lower.progress) /
                (next.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
            (lower.propTravelX + (next.propTravelX - lower.propTravelX) * blend) to
                (lower.propTravelY + (next.propTravelY - lower.propTravelY) * blend)
        }
        val preparedPropRotation = if (preparedInteractionFrames.isEmpty()) null else {
            val upper = preparedInteractionFrames.indexOfFirst { it.progress >= t }
                .let { if (it < 0) preparedInteractionFrames.lastIndex else it }
            val lower = preparedInteractionFrames[(upper - 1).coerceAtLeast(0)]
            val next = preparedInteractionFrames[upper]
            val blend = ((t - lower.progress) /
                (next.progress - lower.progress).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
            lower.propRotationDegrees + (next.propRotationDegrees - lower.propRotationDegrees) * blend
        }
        val preparedContact = preparedContactSample?.first
        // Interaction contact is compiled during preparation and persisted in the scene blueprint.
        // Do not infer a fresh hand target while rendering; scenes without a prepared
        // contact frame simply omit this contact-driven object interaction.
        val contact = preparedContact ?: return
        val baseY = when (kind) {
            3, 9 -> ground - 245f
            4 -> ground - 214f
            2 -> ground - 136f
            1 -> ground - 164f
            5 -> ground - 80f
            6 -> ground - 228f
            7, 12 -> ground - 158f
            8 -> ground - 74f
            10, 11 -> ground - 112f
            else -> ground - 110f
        }
        val arc = if (ballPath) kotlin.math.sin(ballProgress * Math.PI).toFloat() * 105f else 0f
        val legacyY = baseY - arc + if (kind == 1 && !ballPath) abs(kotlin.math.sin(phase)) * 25f else 0f
        // Offset the prop origin by its actual grip location so the
        // palm meets a handle or edge instead of an arbitrary +18,+18 point.
        // Grip offsets are stored with the prepared contact frames, not selected here.
        val preparedGripX = preparedContactSample?.second ?: return
        val preparedGripY = preparedContactSample.third
        val effectiveGripX = if (twoHandedHold) 0f else preparedGripX
        val handX = contact.first - effectiveGripX
        val handY = contact.second - preparedGripY
        val restX = legacyX
        val restY = ground - when (kind) { 1 -> 36f; 2 -> 48f; 3, 4, 9 -> 42f; else -> 18f }
        fun smooth(value: Float): Float {
            val v = value.coerceIn(0f, 1f)
            return v * v * (3f - 2f * v)
        }
        // Give lift/place actions a visible pickup and release instead of teleporting
        // the prop to the hand for the entire scene.
        // Contact is a distinct beat: the prop remains at rest while the hand
        // approaches, attaches only after contact, then follows the wrist.
        val reach = smooth((t - 0.08f) / 0.22f)
        val pickup = smooth((t - 0.30f) / 0.22f)
        val placement = smooth((t - 0.70f) / 0.20f)
        val contactBlend = preparedAttachmentWeight ?: when (action) {
            70 -> pickup
            71 -> 1f - placement
            72, 73, 74, 25 -> reach
            else -> 1f
        }
        val attachedX = restX + (handX - restX) * contactBlend
        val attachedY = restY + (handY - restY) * contactBlend
        val (x, y) = when {
            ballPath -> legacyX to legacyY
            contact == null -> legacyX to legacyY
            action == 70 -> attachedX to attachedY
            action == 71 -> attachedX to attachedY
            action == 33 -> (restX + (handX - restX) * 0.45f + (preparedPropTravel?.first ?: 0f)) to (restY + (handY - restY) * 0.45f + (preparedPropTravel?.second ?: 0f))
            action == 34 -> (restX + (preparedPropTravel?.first ?: 0f) + (handX - restX) * smooth(t * 2f)) to (restY + (handY - restY) * 0.45f + (preparedPropTravel?.second ?: 0f))
            else -> attachedX to attachedY
        }
        c.save(); c.translate(x, y)
        // A small, damped tilt makes pickup/release feel weighted rather than rigid.
        val interactionRotation = preparedPropRotation ?: 0f
        if (interactionRotation != 0f) c.rotate(interactionRotation)
        when (kind) {
            1 -> { p.color=0xFFE9A93D.toInt(); c.drawCircle(0f,0f,34f,p); p.color=0xFF604A39.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=3f; c.drawCircle(0f,0f,34f,p); p.style=Paint.Style.FILL }
            2 -> { p.color=0xFFB94F45.toInt(); c.drawRoundRect(RectF(-42f,-52f,42f,4f),5f,5f,p); p.color=0xFFFFE9C2.toInt(); c.drawRect(-35f,-46f,35f,-3f,p); p.color=0xFF76523A.toInt(); c.drawLine(0f,-45f,0f,-4f,p) }
            3 -> { p.color=0xFF252B35.toInt(); c.drawRoundRect(RectF(-17f,-60f,17f,4f),6f,6f,p); p.color=0xFF79C9D8.toInt(); c.drawRoundRect(RectF(-13f,-53f,13f,-5f),3f,3f,p) }
            4 -> { p.color=0xFFE8D4B4.toInt(); c.drawRoundRect(RectF(-22f,-40f,22f,4f),5f,5f,p); p.color=0xFF76533B.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=5f; c.drawCircle(24f,-20f,11f,p); p.style=Paint.Style.FILL }
            5 -> { p.color=0xFF9A6845.toInt(); c.drawRect(-18f,-3f,18f,12f,p); p.color=0xFF43845B.toInt(); c.drawLine(0f,-3f,0f,-55f,p); c.drawOval(RectF(-34f,-54f,-2f,-30f),p); c.drawOval(RectF(2f,-47f,34f,-22f),p) }
            6,7,8 -> { p.color=0xFF76523A.toInt(); p.strokeWidth=9f; p.strokeCap=Paint.Cap.ROUND; c.drawLine(-4f,8f,22f,-58f,p); p.color=if(kind==6) 0xFFE1A65D.toInt() else 0xFF9AAAB3.toInt(); c.drawRoundRect(RectF(3f,-72f,38f,-54f),4f,4f,p) }
            9 -> { p.color=0xFF343A43.toInt(); c.drawRoundRect(RectF(-36f,-28f,36f,5f),6f,6f,p); p.color=0xFF8BC6D2.toInt(); c.drawCircle(0f,-12f,11f,p) }
            10 -> { p.color=0xFFB47A43.toInt(); c.drawRoundRect(RectF(-40f,-24f,40f,8f),7f,7f,p); p.color=0xFFE0A54E.toInt(); c.drawCircle(-17f,-31f,13f,p); c.drawCircle(13f,-36f,14f,p) }
            11 -> { p.color=0xFFB9824F.toInt(); c.drawRect(-36f,-40f,36f,8f,p); p.color=0xFF805638.toInt(); c.drawLine(0f,-40f,0f,8f,p); c.drawLine(-36f,-17f,36f,-17f,p) }
            12 -> { p.color=0xFF394B5B.toInt(); c.drawRoundRect(RectF(-42f,-52f,42f,-4f),5f,5f,p); p.color=0xFF8CCBD2.toInt(); c.drawRect(-35f,-46f,35f,-12f,p) }
            else -> if (expandedProp != null) drawExpandedProp(c, p, expandedProp)
        }
        c.restore()
    }

    /** Draws additional catalog objects using lightweight Canvas primitives. */
    private fun drawExpandedProp(c: Canvas, p: Paint, prop: String) {
        val category = expandedObjectCatalog.firstOrNull { it.startsWith("$prop|") }?.substringAfterLast('|').orEmpty()
        val dark = 0xFF39434B.toInt()
        val metal = 0xFF9AAAB3.toInt()
        val accent = 0xFFCB7650.toInt()
        when (category) {
            "hand_tools", "power_tools" -> {
                p.color = if (prop.contains("hammer") || prop.contains("mallet")) 0xFF9B6948.toInt() else dark
                c.drawRoundRect(RectF(35f,-88f,48f,-2f),5f,5f,p)
                p.color = if (prop.contains("wrench") || prop.contains("spanner") || prop.contains("pliers") || prop.contains("cutter")) metal else accent
                when {
                    prop.contains("wrench") || prop.contains("spanner") || prop.contains("pliers") || prop.contains("cutter") -> {
                        p.style=Paint.Style.STROKE; p.strokeWidth=12f
                        c.drawOval(RectF(8f,-116f,78f,-60f),p); c.drawLine(43f,-72f,43f,-4f,p); p.style=Paint.Style.FILL
                    }
                    prop.contains("saw") || prop.contains("chainsaw") -> {
                        c.drawRoundRect(RectF(0f,-92f,105f,-72f),5f,5f,p)
                        p.color=metal; for(i in 0..7) c.drawLine(i*13f,-72f,i*13f+7f,-60f,p)
                    }
                    prop.contains("drill") || prop.contains("driver") || prop.contains("grinder") -> {
                        c.drawRoundRect(RectF(10f,-110f,88f,-65f),9f,9f,p); c.drawRect(42f,-65f,60f,-22f,p); c.drawRect(82f,-96f,108f,-86f,p)
                    }
                    else -> c.drawRoundRect(RectF(5f,-122f,100f,-96f),6f,6f,p)
                }
            }
            "clothing" -> {
                p.color=accent
                val garment=Path().apply { moveTo(22f,-112f); lineTo(5f,-88f); lineTo(22f,-72f); lineTo(30f,-82f); lineTo(30f,0f); lineTo(82f,0f); lineTo(82f,-82f); lineTo(92f,-72f); lineTo(108f,-88f); lineTo(90f,-112f); lineTo(68f,-124f); lineTo(44f,-124f); close() }
                c.drawPath(garment,p)
                p.color=0xFFFFD9B8.toInt(); c.drawLine(56f,-118f,56f,-5f,p)
            }
            "footwear" -> {
                p.color=if(prop.contains("boot")) dark else accent
                c.drawRoundRect(RectF(8f,-58f,100f,-16f),18f,18f,p)
                c.drawOval(RectF(58f,-48f,118f,-8f),p)
                p.color=0xFFE8D8C4.toInt(); c.drawRect(15f,-17f,108f,-9f,p)
                if(prop.contains("lace") || prop.contains("sneaker") || prop.contains("shoe")) { p.color=0xFFFFFFFF.toInt(); for(i in 0..2)c.drawLine(48f,-48f+i*8f,70f,-42f+i*8f,p) }
            }
            "kitchen" -> {
                p.color=if(prop.contains("knife") || prop.contains("spoon") || prop.contains("fork") || prop.contains("ladle")) metal else accent
                if(prop.contains("knife") || prop.contains("spoon") || prop.contains("fork") || prop.contains("ladle") || prop.contains("spatula")) {
                    c.drawRoundRect(RectF(38f,-70f,48f,0f),4f,4f,p); c.drawOval(RectF(22f,-112f,64f,-62f),p)
                } else {
                    c.drawRoundRect(RectF(8f,-88f,100f,-8f),14f,14f,p); p.color=metal; c.drawArc(RectF(22f,-112f,86f,-68f),180f,180f,false,p)
                }
            }
            "furniture" -> {
                p.color=0xFF936A4E.toInt(); c.drawRect(8f,-78f,105f,-66f,p); c.drawRect(12f,-130f,25f,-70f,p)
                c.drawRect(88f,-130f,101f,-70f,p); c.drawRect(16f,-66f,25f,0f,p); c.drawRect(88f,-66f,97f,0f,p)
            }
            "electronics" -> {
                p.color=dark; c.drawRoundRect(RectF(8f,-112f,105f,-20f),10f,10f,p)
                p.color=0xFF83C7D5.toInt(); c.drawRoundRect(RectF(15f,-104f,98f,-32f),6f,6f,p)
                p.color=metal; c.drawRect(48f,-20f,64f,-5f,p); c.drawRect(30f,-5f,82f,0f,p)
            }
            "sports" -> {
                p.color=accent
                if(prop.contains("bat") || prop.contains("stick") || prop.contains("club") || prop.contains("racket")) {
                    p.strokeWidth=13f; p.strokeCap=Paint.Cap.ROUND; c.drawLine(22f,-12f,80f,-120f,p)
                    p.color=metal; p.style=Paint.Style.STROKE; p.strokeWidth=5f; c.drawOval(RectF(45f,-145f,105f,-95f),p); p.style=Paint.Style.FILL
                } else { c.drawCircle(54f,-62f,43f,p); p.color=0xFFFFFFFF.toInt(); p.style=Paint.Style.STROKE; p.strokeWidth=3f; c.drawCircle(54f,-62f,28f,p); p.style=Paint.Style.FILL }
            }
            "garden" -> {
                p.color=0xFF76533B.toInt(); c.drawRect(43f,-80f,54f,0f,p)
                p.color=0xFF43845B.toInt(); c.drawCircle(48f,-100f,28f,p)
                p.color=metal; c.drawLine(48f,-28f,100f,-92f,p); c.drawLine(86f,-105f,108f,-85f,p)
            }
            "construction" -> {
                p.color=0xFFB66F4A.toInt(); c.drawRect(5f,-80f,105f,0f,p)
                p.color=0xFFFFD7A2.toInt(); c.drawLine(5f,-52f,105f,-52f,p); c.drawLine(54f,-80f,54f,0f,p)
            }
            "transport" -> {
                p.color=accent; c.drawRoundRect(RectF(0f,-80f,120f,-22f),15f,15f,p)
                p.color=dark; c.drawCircle(26f,-14f,15f,p); c.drawCircle(94f,-14f,15f,p)
                p.color=0xFFE7F0F2.toInt(); c.drawRect(18f,-72f,48f,-46f,p); c.drawRect(70f,-72f,100f,-46f,p)
            }

            "animals" -> {
                p.color = 0xFFB77A45.toInt()
                val body = RectF(12f,-78f,104f,-22f)
                c.drawOval(body,p)
                p.color = 0xFFE6B18A.toInt()
                c.drawCircle(91f,-83f,28f,p)
                p.color = dark
                c.drawCircle(99f,-88f,3.5f,p)
                p.strokeWidth=5f; c.drawLine(25f,-28f,22f,0f,p); c.drawLine(78f,-28f,82f,0f,p)
                if (prop.contains("bird") || prop.contains("parrot") || prop.contains("eagle") || prop.contains("owl") || prop.contains("duck") || prop.contains("peacock") || prop.contains("penguin") || prop.contains("swan") || prop.contains("flamingo")) {
                    p.color=0xFF4B7898.toInt(); c.drawOval(RectF(8f,-100f,95f,-35f),p)
                    p.color=0xFFFFC35C.toInt(); val beak=Path().apply { moveTo(106f,-84f); lineTo(128f,-77f); lineTo(106f,-70f); close() }; c.drawPath(beak,p)
                    p.color=dark; c.drawLine(45f,-38f,45f,0f,p); c.drawLine(72f,-38f,72f,0f,p)
                }
                if (prop.contains("fish") || prop.contains("shark") || prop.contains("whale") || prop.contains("dolphin") || prop.contains("octopus")) {
                    p.color=0xFF5AAFC2.toInt(); c.drawOval(RectF(5f,-92f,112f,-30f),p)
                    val tail=Path().apply { moveTo(8f,-62f); lineTo(-18f,-86f); lineTo(-18f,-38f); close() }; c.drawPath(tail,p)
                    p.color=dark; c.drawCircle(88f,-68f,3f,p)
                }
            }
            "vehicles" -> {
                p.color=accent; c.drawRoundRect(RectF(0f,-82f,132f,-20f),15f,15f,p)
                p.color=0xFFBFE0E8.toInt(); c.drawRoundRect(RectF(20f,-105f,108f,-62f),9f,9f,p)
                p.color=dark; c.drawCircle(28f,-14f,17f,p); c.drawCircle(104f,-14f,17f,p)
                if (prop.contains("airplane") || prop.contains("jet") || prop.contains("helicopter") || prop.contains("rocket") || prop.contains("spaceship") || prop.contains("balloon") || prop.contains("glider") || prop.contains("drone")) {
                    p.color=metal; val wing=Path().apply { moveTo(55f,-110f); lineTo(5f,-145f); lineTo(38f,-105f); lineTo(8f,-72f); lineTo(62f,-91f); lineTo(118f,-72f); lineTo(82f,-108f); close() }; c.drawPath(wing,p)
                }
                if (prop.contains("boat") || prop.contains("ship") || prop.contains("ferry") || prop.contains("yacht") || prop.contains("canoe") || prop.contains("kayak") || prop.contains("submarine")) {
                    p.color=0xFF8E5140.toInt(); val hull=Path().apply { moveTo(0f,-35f); lineTo(132f,-35f); lineTo(105f,0f); lineTo(24f,0f); close() }; c.drawPath(hull,p)
                    p.color=0xFFBFE0E8.toInt(); c.drawRect(48f,-95f,92f,-36f,p)
                }
            }
            "food_agriculture" -> {
                p.color=when { prop.contains("apple") || prop.contains("tomato") -> 0xFFD94F45.toInt(); prop.contains("banana") -> 0xFFFFD34F.toInt(); prop.contains("leaf") || prop.contains("spinach") || prop.contains("cabbage") -> 0xFF4E965C.toInt(); else -> accent }
                if (prop.contains("corn") || prop.contains("wheat") || prop.contains("millet") || prop.contains("grain") || prop.contains("plough") || prop.contains("seedling")) {
                    c.drawRoundRect(RectF(12f,-72f,108f,-8f),12f,12f,p)
                    p.color=0xFF6F9A4B.toInt(); for(n in 0..4) c.drawLine(28f+n*17f,-70f,35f+n*17f,-112f,p)
                } else {
                    c.drawOval(RectF(10f,-100f,110f,-5f),p)
                    p.color=0xFF5A8B48.toInt(); c.drawLine(60f,-96f,68f,-120f,p)
                    p.color=0x44FFFFFF; c.drawOval(RectF(30f,-82f,55f,-55f),p)
                }
            }
            "medical" -> {
                p.color=0xFFF0F1ED.toInt(); c.drawRoundRect(RectF(8f,-112f,108f,-4f),12f,12f,p)
                p.color=0xFFD95155.toInt(); c.drawRect(49f,-90f,67f,-24f,p); c.drawRect(25f,-66f,91f,-48f,p)
                if (prop.contains("wheelchair") || prop.contains("stretcher") || prop.contains("walker") || prop.contains("crutch")) {
                    p.color=metal; p.style=Paint.Style.STROKE; p.strokeWidth=7f
                    c.drawCircle(30f,-5f,24f,p); c.drawCircle(92f,-5f,24f,p); p.style=Paint.Style.FILL
                }
            }
            "music" -> {
                p.color=0xFFB87843.toInt()
                c.drawOval(RectF(15f,-90f,92f,-12f),p)
                c.drawRoundRect(RectF(58f,-132f,112f,-104f),8f,8f,p)
                p.color=metal; p.strokeWidth=2f
                for(n in 0..4) c.drawLine(52f+n*5f,-118f,52f+n*5f,-24f,p)
                if (prop.contains("drum") || prop.contains("tabla") || prop.contains("dhol") || prop.contains("cymbal")) {
                    p.color=0xFF9B6948.toInt(); c.drawOval(RectF(5f,-92f,112f,-45f),p)
                    p.color=0xFFE8D6B8.toInt(); c.drawOval(RectF(5f,-105f,112f,-65f),p)
                }
                if (prop.contains("microphone")) {
                    p.color=dark; c.drawRoundRect(RectF(42f,-128f,68f,-48f),13f,13f,p); c.drawLine(55f,-48f,55f,0f,p)
                }
            }
            "nature" -> {
                p.color=0xFF76533B.toInt(); c.drawRect(48f,-70f,60f,0f,p)
                p.color=0xFF43845B.toInt()
                if (prop.contains("mountain") || prop.contains("volcano") || prop.contains("cave") || prop.contains("dune") || prop.contains("iceberg")) {
                    val peak=Path().apply { moveTo(-5f,0f); lineTo(48f,-125f); lineTo(112f,0f); close() }; c.drawPath(peak,p)
                    p.color=0xFFE8E8E0.toInt(); val snow=Path().apply { moveTo(30f,-82f); lineTo(48f,-125f); lineTo(70f,-80f); lineTo(52f,-91f); close() }; c.drawPath(snow,p)
                } else if (prop.contains("cloud") || prop.contains("rainbow") || prop.contains("lightning") || prop.contains("sun") || prop.contains("moon") || prop.contains("star") || prop.contains("planet") || prop.contains("galaxy") || prop.contains("comet")) {
                    p.color=0xFFFFD16D.toInt(); c.drawCircle(58f,-68f,42f,p)
                    if (prop.contains("cloud")) { p.color=0xFFEAF2F5.toInt(); c.drawCircle(28f,-70f,25f,p); c.drawCircle(58f,-88f,32f,p); c.drawCircle(88f,-68f,25f,p) }
                } else if (prop.contains("waterfall") || prop.contains("river") || prop.contains("lake") || prop.contains("stream") || prop.contains("ocean") || prop.contains("reef") || prop.contains("seaweed")) {
                    p.color=0xFF55AFC5.toInt(); c.drawRoundRect(RectF(0f,-92f,118f,-5f),22f,22f,p)
                    p.color=0xFFB9E8EF.toInt(); c.drawLine(15f,-55f,98f,-55f,p); c.drawLine(30f,-32f,110f,-32f,p)
                } else {
                    c.drawCircle(54f,-88f,42f,p); c.drawCircle(24f,-62f,28f,p); c.drawCircle(84f,-62f,28f,p)
                    if (prop.contains("rose") || prop.contains("lotus") || prop.contains("tulip") || prop.contains("daisy") || prop.contains("lily") || prop.contains("marigold") || prop.contains("sunflower")) {
                        p.color=0xFFE5A0B0.toInt(); c.drawCircle(54f,-95f,19f,p); c.drawCircle(34f,-95f,14f,p); c.drawCircle(74f,-95f,14f,p)
                    }
                }
            }
            "office_school" -> {
                p.color=if(prop.contains("pen") || prop.contains("pencil") || prop.contains("marker") || prop.contains("crayon")) accent else 0xFF547A9B.toInt()
                if(prop.contains("pen") || prop.contains("pencil") || prop.contains("marker") || prop.contains("crayon")) {
                    c.save(); c.rotate(-22f,55f,-55f); c.drawRoundRect(RectF(45f,-120f,62f,-10f),6f,6f,p); p.color=metal; c.drawCircle(53f,-118f,8f,p); c.restore()
                } else {
                    c.drawRoundRect(RectF(8f,-110f,100f,-4f),6f,6f,p); p.color=0xFFFFE7B5.toInt(); for(i in 0..4)c.drawLine(20f,-88f+i*18f,88f,-88f+i*18f,p)
                }
            }
        }
        // Small identifying marks make same-family objects visually distinct.
        p.color=0x66504A42
        val mark=(prop.hashCode().absoluteValue%5).toFloat()
        c.drawCircle(112f,-118f,3f+mark,p)
    }

    /** Adds small supporting people so crowd, family and teamwork scenes are not always solo. */
    private fun drawSupportingCharacters(c: Canvas, p: Paint, prompt: String, w: Int, h: Int, seed: Int, sceneId: Int, t: Float) {
        val people = listOf("person","people","man","woman","boy","girl","child","student","teacher","farmer","worker","family","mother","father","friend","team","crowd","group","doctor","nurse","traveler","traveller","character","hero","व्यक्ति","लड़का","लड़की","महिला","आदमी","बच्चा","परिवार","दोस्त","किसान","शिक्षक","डॉक्टर","नर्स","माँ","पिता").any(prompt::contains)
        if (!people) return
        val random = Random(seed xor sceneId xor prompt.hashCode())
        val count = when {
            listOf("family","team","crowd","group","people","friends").any(prompt::contains) -> 2
            else -> 1
        }
        repeat(count) { i ->
            val x = if (i == 0) w * 0.18f else w * 0.80f
            val ground = h * 0.90f
            val scale = if (i == 0) 0.48f else 0.56f
            val palette = characterPalette(random.nextInt())
            val phase = t * (Math.PI * 2.0).toFloat() + i * 1.8f
            val bob = kotlin.math.sin(phase) * 4f
            val armSwing = kotlin.math.sin(phase) * 7f
            c.save(); c.translate(0f, bob); c.scale(1.16f, 1.16f, x, ground)
            p.color = 0x44000000
            c.drawOval(RectF(x-35f,ground-5f,x+35f,ground+8f),p)
            p.color = palette[3]
            c.drawRoundRect(RectF(x-17f,ground-72f,x-4f,ground-4f),6f,6f,p)
            c.drawRoundRect(RectF(x+4f,ground-72f,x+17f,ground-4f),6f,6f,p)
            p.color = palette[0]
            val torso=Path().apply { moveTo(x-25f,ground-150f); quadTo(x,ground-166f,x+25f,ground-150f); lineTo(x+20f,ground-68f); lineTo(x-20f,ground-68f); close() }
            c.drawPath(torso,p)
            p.color=palette[1]; p.strokeWidth=10f; p.strokeCap=Paint.Cap.ROUND
            c.drawLine(x-22f,ground-140f,x-31f-armSwing,ground-78f,p); c.drawLine(x+22f,ground-140f,x+31f+armSwing,ground-78f,p)
            p.color=palette[2]; c.drawCircle(x,ground-184f,22f,p)
            c.restore()
        }
    }

    private fun drawRoom(c: Canvas, p: Paint, r: Random, w: Int, h: Int, night: Boolean) {
        p.color = if (night) 0xFF273044.toInt() else 0xFFD7C5AC.toInt()
        c.drawRect(0f, h * 0.68f, w.toFloat(), h.toFloat(), p)
        p.color = if (night) 0xFF34445B.toInt() else 0xFFB18E70.toInt()
        c.drawRect(0f, h * 0.72f, w.toFloat(), h.toFloat(), p)
        p.color = if (night) 0xFF7D9AB0.toInt() else 0xFF8BC3D0.toInt()
        c.drawRoundRect(RectF(70f, 190f, 340f, 570f), 12f, 12f, p)
        p.color = 0xFFEEE2C9.toInt()
        p.strokeWidth = 12f
        c.drawLine(205f, 190f, 205f, 570f, p)
        c.drawLine(70f, 380f, 340f, 380f, p)
        p.color = 0xFF684A3B.toInt()
        c.drawRect(390f, 660f, 650f, 760f, p)
        c.drawRect(415f, 760f, 440f, 980f, p)
        c.drawRect(600f, 760f, 625f, 980f, p)
        p.color = 0xFFB77B50.toInt()
        c.drawRoundRect(RectF(60f, 930f, 660f, 1110f), 38f, 38f, p)
        p.color = 0xFFDFB58A.toInt()
        c.drawRoundRect(RectF(85f, 900f, 635f, 1005f), 34f, 34f, p)
        p.color = 0xFF594A42.toInt()
        c.drawRect(0f, h * 0.91f, w.toFloat(), h.toFloat(), p)
    }


    /** Lightweight quadruped/bird rig for story beats whose lead subject is an animal. */
    private fun drawAnimalSubject(
        canvas: Canvas, scene: Scene, t: Float, action: Int, paint: Paint, prompt: String
    ) {
        val width = 720f
        val height = 1280f
        val indoor = listOf("room", "house", "home", "inside", "कमरा", "घर").any(prompt::contains)
        val ground = if (indoor) height * .88f else height * .91f
        val cx = width * .48f + (scene.id.absoluteValue % 5 - 2) * 24f
        val scale = if (indoor) .82f else .92f
        val motion = ProceduralMotionEngine.evaluate(action, t, scale)
        val phase = t * (Math.PI * 2.0).toFloat()
        val gait = kotlin.math.sin(phase)
        val tail = kotlin.math.sin(phase * 1.7f) * 18f
        val bird = listOf("bird", "parrot", "eagle", "sparrow", "पक्षी", "तोता", "चिड़िया").any(prompt::contains)
        val palette = intArrayOf(0xFFB77A4D.toInt(), 0xFF80543C.toInt(), 0xFF3D302B.toInt())
        canvas.save()
        canvas.translate(motion.rootX, motion.rootY)
        canvas.scale(scale, scale, cx, ground)
        if (bird) {
            paint.color = palette[0]
            canvas.drawOval(RectF(cx - 48f, ground - 180f, cx + 48f, ground - 105f), paint)
            paint.color = palette[1]
            val wing = abs(gait) * 42f
            val wingPath = Path().apply { moveTo(cx - 10f, ground - 160f); quadTo(cx - 100f, ground - 210f - wing, cx - 48f, ground - 120f); close() }
            canvas.drawPath(wingPath, paint)
            paint.color = 0xFFE2A348.toInt()
            val beak = Path().apply { moveTo(cx + 42f, ground - 160f); lineTo(cx + 78f, ground - 148f); lineTo(cx + 42f, ground - 138f); close() }
            canvas.drawPath(beak, paint)
            paint.color = 0xFF282321.toInt()
            canvas.drawCircle(cx + 24f, ground - 164f, 5f, paint)
        } else {
            val bodyY = ground - 150f + motion.bodyBob
            paint.color = palette[0]
            canvas.drawOval(RectF(cx - 76f, bodyY - 44f, cx + 72f, bodyY + 36f), paint)
            paint.color = palette[1]
            canvas.drawCircle(cx + 72f, bodyY - 30f, 42f, paint)
            // Ears and muzzle distinguish the animal head from a human silhouette.
            val ear = Path().apply { moveTo(cx + 48f, bodyY - 54f); lineTo(cx + 54f, bodyY - 100f); lineTo(cx + 75f, bodyY - 56f); close() }
            canvas.drawPath(ear, paint)
            canvas.drawCircle(cx + 103f, bodyY - 18f, 22f, paint)
            paint.color = 0xFF292421.toInt()
            canvas.drawCircle(cx + 83f, bodyY - 40f, 5f, paint)
            canvas.drawCircle(cx + 118f, bodyY - 18f, 4f, paint)
            paint.color = palette[1]
            val tailPath = Path().apply { moveTo(cx - 70f, bodyY - 15f); quadTo(cx - 112f, bodyY - 70f + tail, cx - 125f, bodyY - 25f + tail); }
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 13f; paint.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(tailPath, paint); paint.style = Paint.Style.FILL
            paint.color = palette[2]
            val stride = if (action in setOf(1, 2, 27, 53, 55, 58, 59, 62, 64, 68, 69)) gait * 30f else gait * 5f
            for (leg in 0..3) {
                val lx = cx - 48f + leg * 30f
                val swing = if (leg % 2 == 0) stride else -stride
                canvas.drawLine(lx, bodyY + 20f, lx + swing * .35f, ground - 12f - abs(swing) * .25f, paint)
                canvas.drawLine(lx + swing * .35f, ground - 12f - abs(swing) * .25f, lx + swing, ground - 3f, paint)
            }
        }
        canvas.restore()
    }

    /**
     * Narration-driven character acting. Each action has a distinct readable pose
     * and a small looped movement; all drawing remains procedural and offline.
     */
    /**
     * Draws the actual 17-joint FineGym pose sequence for explicitly gymnastic
     * narration. Other story actions continue using the general 2D motion rig.
     */
    private fun drawFineGymPose(
        canvas: Canvas, scene: Scene, t: Float, paint: Paint, prompt: String
    ): Boolean {
        val pose = FineGymPoseLibrary.frameFor(scene.id, t) ?: return false
        val width = 720f
        val height = 1280f
        val indoor = listOf("gym", "hall", "indoor", "arena", "कक्ष").any(prompt::contains)
        val cx = width * 0.5f
        val ground = if (indoor) height * 0.88f else height * 0.91f
        val actorWidth = 270f
        val actorHeight = 420f
        val palette = characterPalette(scene.characterSeed)
        val points = pose.points
        fun point(index: Int): Pair<Float, Float> {
            val joint = points[index]
            return (cx + (joint.x - 0.5f) * actorWidth) to (ground - joint.y * actorHeight)
        }
        val bones = arrayOf(
            5 to 6, 5 to 7, 7 to 9, 6 to 8, 8 to 10,
            5 to 11, 6 to 12, 11 to 12,
            11 to 13, 13 to 15, 12 to 14, 14 to 16,
            0 to 1, 0 to 2, 1 to 3, 2 to 4
        )

        paint.style = Paint.Style.FILL
        paint.color = 0x44000000
        canvas.drawOval(RectF(cx - 92f, ground - 12f, cx + 92f, ground + 10f), paint)

        // A filled torso keeps the source skeleton readable as a story character.
        if (points[5].confidence > 0.2f && points[6].confidence > 0.2f &&
            points[11].confidence > 0.2f && points[12].confidence > 0.2f) {
            val leftShoulder = point(5)
            val rightShoulder = point(6)
            val leftHip = point(11)
            val rightHip = point(12)
            val torso = Path().apply {
                moveTo(leftShoulder.first, leftShoulder.second)
                lineTo(rightShoulder.first, rightShoulder.second)
                lineTo(rightHip.first, rightHip.second)
                lineTo(leftHip.first, leftHip.second)
                close()
            }
            paint.color = palette[0]
            canvas.drawPath(torso, paint)
        }

        paint.color = palette[1]
        paint.strokeWidth = 20f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        for ((from, to) in bones) {
            if (points[from].confidence < 0.18f || points[to].confidence < 0.18f) continue
            val a = point(from)
            val b = point(to)
            paint.strokeWidth = if (from in 5..12 && to in 5..12) 24f else 17f
            canvas.drawLine(a.first, a.second, b.first, b.second, paint)
        }

        // Draw the head from the face landmarks when present, otherwise shoulder midpoint.
        val headCenter = when {
            points[0].confidence > 0.18f -> point(0)
            points[1].confidence > 0.18f && points[2].confidence > 0.18f -> {
                val left = point(1); val right = point(2)
                ((left.first + right.first) / 2f) to ((left.second + right.second) / 2f)
            }
            else -> {
                val left = point(5); val right = point(6)
                ((left.first + right.first) / 2f) to ((left.second + right.second) / 2f - 42f)
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = palette[1]
        canvas.drawCircle(headCenter.first, headCenter.second, 25f, paint)

        paint.color = palette[4]
        for (joint in points) {
            if (joint.confidence < 0.35f) continue
            val x = cx + (joint.x - 0.5f) * actorWidth
            val y = ground - joint.y * actorHeight
            canvas.drawCircle(x, y, 5.5f, paint)
        }
        return true
    }

    private fun drawAnimatedSubject(
        canvas: Canvas, scene: Scene, t: Float, action: Int, paint: Paint, style: IllustrationStyle,
        preparedMotionFrames: List<PreparedCharacterMotionFrame> = emptyList(),
        preparedJointFrames: List<PreparedCharacterJointFrame> = emptyList(),
        preparedCharacterDesign: PreparedCharacterDesign? = null
    ) {
        val prompt = (scene.visualPrompt + " " + scene.narration + " " + scene.subjectDescription + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ") + " " + scene.environmentDescription).lowercase()
        val people = listOf("person", "people", "man", "woman", "boy", "girl", "child",
            "student", "teacher", "farmer", "worker", "family", "mother", "father",
            "friend", "traveler", "traveller", "character", "hero", "doctor", "nurse",
            "chef", "artist", "musician", "shopkeeper", "vendor", "mechanic", "driver",
            "gymnast", "gymnastics", "acrobat", "acrobatics", "जिम्नास्ट", "कलाबाज़", "कलाबाज", "व्यक्ति", "लड़का", "लड़की", "महिला", "आदमी", "बच्चा", "परिवार", "दोस्त",
            "किसान", "शिक्षक", "डॉक्टर", "रसोइया").any(prompt::contains)
        val animal = listOf("dog", "puppy", "cat", "kitten", "horse", "cow", "bull", "goat",
            "sheep", "deer", "elephant", "lion", "tiger", "rabbit", "monkey", "bird",
            "parrot", "eagle", "sparrow", "कुत्ता", "कुत्ते", "बिल्ली", "घोड़ा", "गाय",
            "बकरी", "भेड़", "हिरण", "हाथी", "शेर", "बाघ", "खरगोश", "बंदर", "पक्षी", "तोता").any(prompt::contains)
        if (!people) {
            if (animal) drawAnimalSubject(canvas, scene, t, action, paint, prompt)
            return
        }
        if (animal) drawAnimalSubject(canvas, scene, t, action, paint, prompt)

        if (FineGymPoseLibrary.shouldUse(prompt) && drawFineGymPose(canvas, scene, t, paint, prompt)) {
            return
        }

        val width = 720f
        val height = 1280f
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "कमरा", "घर", "रसोई", "दफ्तर", "कार्यालय", "कक्षा").any(prompt::contains)
        val city = listOf("city", "town", "street", "building", "urban", "road", "market", "शहर", "सड़क", "बाजार", "दुकान", "गली", "स्टेशन").any(prompt::contains)
        // Compose each shot from its actual visual content, not the repeated scene ID.
        // This changes subject placement and framing across otherwise similar stories.
        val compositionSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
        val composition = Math.floorMod(compositionSeed, 5)
        val centerRatio = floatArrayOf(0.44f, 0.50f, 0.56f, 0.41f, 0.59f)[composition]
        val cx = width * centerRatio + if (city) 12f else 0f
        val ground = if (indoor) height * 0.88f else height * 0.91f
        val scale = (if (indoor) 0.88f else 1f) * floatArrayOf(0.94f, 1.00f, 1.07f, 1.03f, 1.03f)[composition]
        // The hybrid motion engine evaluates deterministic action keyframes for each exported frame.
        val liveMotion = ProceduralMotionEngine.evaluate(action, t, scale)
        val motion = samplePreparedMotion(liveMotion, preparedMotionFrames, t, scale)
        val movementPhase = t * (Math.PI * 2.0).toFloat()
        val isClimbing = motion.family == ProceduralMotionEngine.Family.CLIMB
        val travelX = motion.rootX
        canvas.save()
        canvas.translate(travelX, motion.rootY)
        // A restrained range of wide/medium/closer character framing keeps the
        // subject readable while avoiding identical full-body framing in every shot.
        val subjectZoom = floatArrayOf(1.02f, 1.10f, 1.16f, 1.06f, 1.12f)[composition]
        val savedAppearance = preparedCharacterDesign
            ?: throw IllegalStateException("Prepared character design is missing. Prepare the character before rendering.")
        // Character proportions are compiled and stored before rendering. Apply the
        // saved age/build dimensions here; never infer a new body type in the renderer.
        canvas.scale(
            subjectZoom * savedAppearance.bodyWidthScale.coerceIn(0.82f, 1.22f),
            subjectZoom * savedAppearance.bodyHeightScale.coerceIn(0.62f, 1.05f),
            cx, ground
        )
        if (style == IllustrationStyle.STICK_FIGURE) {
            drawStickFigure(canvas, cx, ground, scale, t, action, paint)
            canvas.restore()
            return
        }
        val palette = characterPalette(scene.characterSeed)
        val characterDesign = CharacterDesignLibrary.Design(
            savedAppearance.designId, savedAppearance.outfitColor, savedAppearance.trousersColor,
            savedAppearance.accentColor,
            runCatching { CharacterDesignLibrary.Accessory.valueOf(savedAppearance.accessory) }
                .getOrDefault(CharacterDesignLibrary.Accessory.NONE)
        ).also {
            palette[1] = savedAppearance.skinToneColor
            palette[2] = savedAppearance.hairColor
        }
        CharacterDesignLibrary.applyPalette(palette, characterDesign)
        val phase = t * (Math.PI * 2.0).toFloat()
        val turningCue = listOf("turn", "turning", "turns", "turn around", "turns around", "मुड़", "मोड़", "घूम", "घूमता", "घूमती").any(prompt::contains)
        val turnEnvelope = kotlin.math.sin(Math.PI.toFloat() * t)
        val turnDirection = if ((prompt.hashCode() and 1) == 0) 1f else -1f
        val turnAngle = if (turningCue) turnDirection * turnEnvelope * 9f else 0f
        // Use the action engine's cadence for gestures too, so hands, torso,
        // feet and props no longer drift out of sync on repeated actions.
        val wave = motion.alternating
        val fastWave = kotlin.math.sin(phase * 2f)
        val isSitting = action == 3
        val hip = ground - when (action) { 3, 30, 54 -> 170f * scale; 29 -> 142f * scale; 31 -> 180f * scale; else -> 92f * scale }
        val shoulderScale = savedAppearance.shoulderWidthScale.coerceIn(0.82f, 1.22f)
        val limbScale = savedAppearance.limbThicknessScale.coerceIn(0.82f, 1.22f)
        val legWidthScale = savedAppearance.legWidthScale.coerceIn(0.86f, 1.18f)
        val upperArmLengthScale = savedAppearance.upperArmLengthScale.coerceIn(0.90f, 1.10f)
        val forearmLengthScale = savedAppearance.forearmLengthScale.coerceIn(0.90f, 1.10f)
        val thighLengthScale = savedAppearance.thighLengthScale.coerceIn(0.82f, 1.10f)
        val shinLengthScale = savedAppearance.shinLengthScale.coerceIn(0.82f, 1.10f)
        val shoulderPivotScale = savedAppearance.shoulderPivotScale.coerceIn(0.90f, 1.10f)
        val hipPivotScale = savedAppearance.hipPivotScale.coerceIn(0.90f, 1.10f)
        val elbowBendScale = savedAppearance.elbowBendScale.coerceIn(0.85f, 1.15f)
        val kneeBendScale = savedAppearance.kneeBendScale.coerceIn(0.85f, 1.15f)
        val bodyTop = hip - 158f * scale
        val shoulder = bodyTop + 52f * scale
        val lean = motion.torsoLean
        // Subtle breathing and weight shifts keep even neutral scenes alive.
        val breathing = kotlin.math.sin(phase * 0.5f) * 2.4f * scale
        val bob = motion.bodyBob
        // Work and hand-tool actions stay planted: their motion comes from
        // bending, shifting weight and repeated contact, not an unrelated walk cycle.
        val plantedWork = action in setOf(15, 16, 19, 20, 22, 23, 24, 25, 26, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)
        val workCycle = kotlin.math.sin(phase * 2f)
        val workDip = motion.workBend
        val stride = motion.stride
        val alternatingLeg = kotlin.math.sin(phase)
        val stepLift = abs(alternatingLeg) * 24f * scale

        // Draw a subtle contact shadow and a visible sole edge so planted shoes
        // read as touching the floor instead of floating above it.
        fun drawFootContact(x: Float, y: Float, width: Float, contactStrength: Float = 1f) {
            val strength = contactStrength.coerceIn(0f, 1f)
            if (strength <= 0.01f) return
            val previousColor = paint.color
            val previousStyle = paint.style
            val previousStroke = paint.strokeWidth
            val shadowAlpha = (0x26 * strength).toInt().coerceIn(0, 0x26)
            val soleAlpha = (0xFF * strength).toInt().coerceIn(0, 0xFF)
            // A lifted foot has a smaller, tighter contact shadow before it
            // fades away; scaling only alpha made the shadow look detached.
            val contactWidth = width * (0.68f + 0.32f * strength)
            val shadowDepth = scale * (1.5f + 2f * strength)
            paint.color = shadowAlpha shl 24
            paint.style = Paint.Style.FILL
            canvas.drawOval(RectF(x - contactWidth * 0.5f, y - shadowDepth * 0.5f,
                x + contactWidth * 0.5f, y + shadowDepth), paint)
            paint.color = (soleAlpha shl 24) or 0x00403A35
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f * scale
            canvas.drawLine(x - contactWidth * 0.42f, y, x + contactWidth * 0.42f, y, paint)
            paint.color = previousColor
            paint.style = previousStyle
            paint.strokeWidth = previousStroke
        }

        // Shift the leg rig under the torso as weight transfers from one foot
        // to the other. Keep seated poses planted and avoid exaggerated sway.
        val balanceShift = when {
            isSitting -> 0f
            // During locomotion, translating the complete leg rig also drags
            // the stance shoe sideways. Keep travel feet in world-space while
            // retaining the small weight shift for stationary actions.
            motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT -> 0f
            else -> (motion.torsoLean * 0.18f +
                motion.alternating * (if (plantedWork) 5f else 9f) * scale)
                .coerceIn(-13f * scale, 13f * scale)
        }
        canvas.save()
        canvas.translate(balanceShift, 0f)
        // During walking/running, roll the pelvis subtly over the planted-foot
        // line. Pivoting at ground level keeps the stance shoes close to their
        // contact points while the hip line shifts naturally from side to side.
        val gaitHipRoll = if (!isSitting &&
            (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT)) {
            (motion.alternating * 1.15f).coerceIn(-1.6f, 1.6f)
        } else 0f
        canvas.rotate(gaitHipRoll, cx, ground)
        // Lower-body width is a prepared character attribute. Scale the complete
        // leg/foot rig around the pelvis-to-ground axis so knee and ankle positions
        // remain connected while the gait is evaluated.
        canvas.scale(legWidthScale, 1f, cx, ground)
        paint.color = palette[3]
        paint.strokeWidth = 25f * scale * limbScale
        paint.strokeCap = Paint.Cap.ROUND
        if (action == 30) {
            // Cycling: seated pelvis and crank-driven alternating knee/ankle arcs.
            val crank = phase * 2f
            val crankX = cx + 4f * scale
            val crankY = ground - 64f * scale
            val radius = 48f * scale
            val leftX = crankX + kotlin.math.cos(crank) * radius
            val leftY = crankY + kotlin.math.sin(crank) * radius
            val rightX = crankX + kotlin.math.cos(crank + Math.PI.toFloat()) * radius
            val rightY = crankY + kotlin.math.sin(crank + Math.PI.toFloat()) * radius
            canvas.drawLine(cx - 18f * scale, hip, cx - 42f * scale, hip + 42f * scale, paint)
            canvas.drawLine(cx - 42f * scale, hip + 42f * scale, leftX, leftY, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 42f * scale, hip + 42f * scale, paint)
            canvas.drawLine(cx + 42f * scale, hip + 42f * scale, rightX, rightY, paint)
            paint.color = palette[4]
            canvas.drawCircle(crankX, crankY, 7f * scale, paint)
            canvas.drawRoundRect(RectF(leftX - 17f * scale, leftY - 7f * scale, leftX + 17f * scale, leftY + 7f * scale), 5f, 5f, paint)
            canvas.drawRoundRect(RectF(rightX - 17f * scale, rightY - 7f * scale, rightX + 17f * scale, rightY + 7f * scale), 5f, 5f, paint)
        } else if (action == 54) {
            // Rowing: bent seated legs brace against the boat during each stroke.
            val compression = (0.5f + 0.5f * wave) * 24f * scale
            val kneeY = ground - 76f * scale + compression
            canvas.drawLine(cx - 18f * scale, hip, cx - 54f * scale, kneeY, paint)
            canvas.drawLine(cx - 54f * scale, kneeY, cx - 70f * scale, ground - 12f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 54f * scale, kneeY, paint)
            canvas.drawLine(cx + 54f * scale, kneeY, cx + 70f * scale, ground - 12f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 92f * scale, ground - 20f * scale, cx - 52f * scale, ground), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 52f * scale, ground - 20f * scale, cx + 92f * scale, ground), 8f, 8f, paint)
        } else if (action == 29) {
            // Crawling: low pelvis, alternating bent knees and palms close to floor.
            val crawl = wave * 18f * scale
            val leftKneeX = cx - 44f * scale + crawl
            val rightKneeX = cx + 44f * scale - crawl
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, ground - 48f * scale, paint)
            canvas.drawLine(leftKneeX, ground - 48f * scale, cx - 62f * scale - crawl, ground - 8f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, ground - 48f * scale, paint)
            canvas.drawLine(rightKneeX, ground - 48f * scale, cx + 62f * scale + crawl, ground - 8f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 80f * scale - crawl, ground - 15f * scale, cx - 42f * scale - crawl, ground + 2f * scale), 7f, 7f, paint)
            canvas.drawRoundRect(RectF(cx + 42f * scale + crawl, ground - 15f * scale, cx + 80f * scale + crawl, ground + 2f * scale), 7f, 7f, paint)
        } else if (action == 31) {
            // Swimming: flutter kick, alternating lower-leg extension.
            val flutter = wave * 28f * scale
            canvas.drawLine(cx - 18f * scale, hip, cx - 48f * scale, ground - 58f * scale - flutter, paint)
            canvas.drawLine(cx - 48f * scale, ground - 58f * scale - flutter, cx - 88f * scale, ground - 24f * scale + flutter, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 48f * scale, ground - 58f * scale + flutter, paint)
            canvas.drawLine(cx + 48f * scale, ground - 58f * scale + flutter, cx + 88f * scale, ground - 24f * scale - flutter, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 106f * scale, ground - 32f * scale + flutter, cx - 72f * scale, ground - 15f * scale + flutter), 7f, 7f, paint)
            canvas.drawRoundRect(RectF(cx + 72f * scale, ground - 32f * scale - flutter, cx + 106f * scale, ground - 15f * scale - flutter), 7f, 7f, paint)
        } else if (isSitting) {
            canvas.drawLine(cx - 18f * scale, hip, cx - 68f * scale, hip + 45f * scale, paint)
            canvas.drawLine(cx - 68f * scale, hip + 45f * scale, cx - 68f * scale, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 72f * scale, hip + 45f * scale, paint)
            canvas.drawLine(cx + 72f * scale, hip + 45f * scale, cx + 72f * scale, ground - 10f * scale, paint)
        } else if (isClimbing) {
            val climbStep = motion.footLift
            val leftFootY = ground - 8f * scale - climbStep
            val rightFootY = ground - 8f * scale - (34f * scale - climbStep).coerceAtLeast(0f)
            val leftKneeX = cx - 58f * scale + climbStep
            val rightKneeX = cx + 58f * scale - climbStep
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, hip + 72f * scale, paint)
            canvas.drawLine(leftKneeX, hip + 72f * scale, cx - 42f * scale - climbStep, leftFootY, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, hip + 48f * scale, paint)
            canvas.drawLine(rightKneeX, hip + 48f * scale, cx + 42f * scale + climbStep, rightFootY, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 62f * scale + climbStep, leftFootY - 10f * scale, cx - 22f * scale + climbStep, leftFootY + 8f * scale), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 22f * scale - climbStep, rightFootY - 10f * scale, cx + 62f * scale - climbStep, rightFootY + 8f * scale), 8f, 8f, paint)
        } else if (action == 60) {
            // Kneeling: both knees lower toward the floor while hips stay above them.
            val kneeY = ground - 30f * scale + abs(alternatingLeg) * 3f * scale
            canvas.drawLine(cx - 18f * scale, hip, cx - 54f * scale, kneeY, paint)
            canvas.drawLine(cx - 54f * scale, kneeY, cx - 84f * scale, ground - 8f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 54f * scale, kneeY, paint)
            canvas.drawLine(cx + 54f * scale, kneeY, cx + 84f * scale, ground - 8f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 102f * scale, ground - 17f * scale, cx - 62f * scale, ground + 2f * scale), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 62f * scale, ground - 17f * scale, cx + 102f * scale, ground + 2f * scale), 8f, 8f, paint)
        } else if (action == 37) {
            // Kicking: plant one leg and swing the other through a clear forward arc.
            val kick = abs(alternatingLeg) * 58f * scale
            val plantedKneeX = cx - 38f * scale
            val swingKneeX = cx + 48f * scale + kick * .28f
            val swingFootX = cx + 58f * scale + kick
            val swingFootY = ground - 12f * scale - kick * .55f
            canvas.drawLine(cx - 18f * scale, hip, plantedKneeX, ground - 78f * scale, paint)
            canvas.drawLine(plantedKneeX, ground - 78f * scale, cx - 24f * scale, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, swingKneeX, ground - 72f * scale - kick * .18f, paint)
            canvas.drawLine(swingKneeX, ground - 72f * scale - kick * .18f, swingFootX, swingFootY, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 44f * scale, ground - 20f * scale, cx - 4f * scale, ground), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(swingFootX - 18f * scale, swingFootY - 8f * scale, swingFootX + 26f * scale, swingFootY + 10f * scale), 8f, 8f, paint)
        } else if (action == 12) {
            // Dance steps alternate weight and lift each foot instead of sliding both feet.
            val leftLift = maxOf(0f, alternatingLeg) * 34f * scale
            val rightLift = maxOf(0f, -alternatingLeg) * 34f * scale
            val leftKneeX = cx - 38f * scale - alternatingLeg * 14f * scale
            val rightKneeX = cx + 38f * scale - alternatingLeg * 14f * scale
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, ground - 78f * scale + leftLift * .25f, paint)
            canvas.drawLine(leftKneeX, ground - 78f * scale + leftLift * .25f, cx - 24f * scale - alternatingLeg * 18f * scale, ground - 10f * scale - leftLift, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, ground - 78f * scale + rightLift * .25f, paint)
            canvas.drawLine(rightKneeX, ground - 78f * scale + rightLift * .25f, cx + 24f * scale - alternatingLeg * 18f * scale, ground - 10f * scale - rightLift, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 44f * scale - alternatingLeg * 18f * scale, ground - 20f * scale - leftLift, cx - 4f * scale - alternatingLeg * 18f * scale, ground - leftLift), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 4f * scale - alternatingLeg * 18f * scale, ground - 20f * scale - rightLift, cx + 44f * scale - alternatingLeg * 18f * scale, ground - rightLift), 8f, 8f, paint)
        } else if (plantedWork) {
            val shift = if (action == 22 || action == 23 || action == 24 || action == 25 || action == 48) workCycle * 3f * scale else workCycle * 7f * scale
            // Alternate knee compression to show weight transfer while the feet stay grounded.
            val leftBend = workDip + maxOf(0f, workCycle) * 5f * scale
            val rightBend = workDip + maxOf(0f, -workCycle) * 5f * scale
            val leftKneeX = cx - 42f * scale - shift
            val rightKneeX = cx + 42f * scale + shift
            val leftKneeY = ground - 76f * scale + leftBend
            val rightKneeY = ground - 76f * scale + rightBend
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, leftKneeY, paint)
            canvas.drawLine(leftKneeX, leftKneeY, cx - 28f * scale - shift, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, rightKneeY, paint)
            canvas.drawLine(rightKneeX, rightKneeY, cx + 28f * scale + shift, ground - 10f * scale, paint)
            paint.color = palette[4]
            drawFootContact(cx - 29f * scale - shift, ground - 1f * scale, 42f * scale)
            drawFootContact(cx + 29f * scale + shift, ground - 1f * scale, 42f * scale)
            canvas.drawRoundRect(RectF(cx - 50f * scale - shift, ground - 20f * scale, cx - 8f * scale - shift, ground), 9f, 9f, paint)
            canvas.drawRoundRect(RectF(cx + 8f * scale + shift, ground - 20f * scale, cx + 50f * scale + shift, ground), 9f, 9f, paint)
        } else {
            val leftSwing = if (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT) motion.leftFootOffset else stride
            val rightSwing = if (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT) motion.rightFootOffset else -stride
            val leftLift = motion.leftFootLift
            val rightLift = motion.rightFootLift
            val leftHipX = cx - 18f * scale * hipPivotScale
            val rightHipX = cx + 18f * scale * hipPivotScale
            val jointFrame = samplePreparedJoints(preparedJointFrames, t)
            val leftKneeX = cx + (jointFrame?.leftKneeX ?: (-28f * kneeBendScale + leftSwing * 0.42f)) * scale
            val rightKneeX = cx + (jointFrame?.rightKneeX ?: (28f * kneeBendScale + rightSwing * 0.42f)) * scale
            val leftKneeY = ground + (jointFrame?.leftKneeY ?: (-82f * thighLengthScale - leftLift * 0.35f)) * scale
            val rightKneeY = ground + (jointFrame?.rightKneeY ?: (-82f * thighLengthScale - rightLift * 0.35f)) * scale
            val leftAnkleX = cx + (jointFrame?.leftAnkleX ?: (-20f + leftSwing)) * scale
            val rightAnkleX = cx + (jointFrame?.rightAnkleX ?: (20f + rightSwing)) * scale
            val preparedLeftAnkleY = jointFrame?.leftAnkleY ?: (-12f * shinLengthScale - leftLift)
            val preparedRightAnkleY = jointFrame?.rightAnkleY ?: (-12f * shinLengthScale - rightLift)
            // Ease the ankle back to the exact sole-on-ground height as the saved
            // plant weight settles, preventing a small floating gap after landing.
            val leftPlant = jointFrame?.leftFootPlant ?: 0f
            val rightPlant = jointFrame?.rightFootPlant ?: 0f
            val leftAnkleY = ground + (preparedLeftAnkleY + (-12f - preparedLeftAnkleY) * leftPlant) * scale
            val rightAnkleY = ground + (preparedRightAnkleY + (-12f - preparedRightAnkleY) * rightPlant) * scale
            // Use the prepared ankle trajectory as the source of truth for foot contact
            // and toe-off, so shoe rotation cannot disagree with the saved leg keyframes.
            val leftFootLiftForRig = jointFrame?.let { (-12f - it.leftAnkleY).coerceAtLeast(0f) } ?: leftLift
            val rightFootLiftForRig = jointFrame?.let { (-12f - it.rightAnkleY).coerceAtLeast(0f) } ?: rightLift
            canvas.drawLine(leftHipX, hip, leftKneeX, leftKneeY, paint)
            canvas.drawLine(leftKneeX, leftKneeY, leftAnkleX, leftAnkleY, paint)
            canvas.drawLine(rightHipX, hip, rightKneeX, rightKneeY, paint)
            canvas.drawLine(rightKneeX, rightKneeY, rightAnkleX, rightAnkleY, paint)
            // Knee caps and slim calf highlights make the thigh/shin hinge
            // readable in motion instead of looking like two straight sticks.
            canvas.drawCircle(leftKneeX, leftKneeY, 11f * scale, paint)
            canvas.drawCircle(rightKneeX, rightKneeY, 11f * scale, paint)
            val legColor = paint.color
            paint.color = 0x33FFFFFF
            paint.strokeWidth = 3f * scale
            canvas.drawLine(
                leftKneeX + (leftAnkleX - leftKneeX) * .20f - 3f * scale,
                leftKneeY + (leftAnkleY - leftKneeY) * .20f,
                leftKneeX + (leftAnkleX - leftKneeX) * .72f - 3f * scale,
                leftKneeY + (leftAnkleY - leftKneeY) * .72f, paint
            )
            canvas.drawLine(
                rightKneeX + (rightAnkleX - rightKneeX) * .20f + 3f * scale,
                rightKneeY + (rightAnkleY - rightKneeY) * .20f,
                rightKneeX + (rightAnkleX - rightKneeX) * .72f + 3f * scale,
                rightKneeY + (rightAnkleY - rightKneeY) * .72f, paint
            )
            paint.color = legColor
            paint.strokeWidth = 25f * scale * limbScale
            paint.color = palette[4]
            // Fade ground contact continuously during toe-off instead of
            // popping the shadow and sole on/off at a single lift threshold.
            // Ease contact loss and toe-off rotation with a smoothstep curve.
            // This avoids a linear-looking fade and softens the heel's lift at both ends.
            val leftLiftRatio = (leftFootLiftForRig / 18f).coerceIn(0f, 1f)
            val rightLiftRatio = (rightFootLiftForRig / 18f).coerceIn(0f, 1f)
            val leftToeOff = leftLiftRatio * leftLiftRatio * (3f - 2f * leftLiftRatio)
            val rightToeOff = rightLiftRatio * rightLiftRatio * (3f - 2f * rightLiftRatio)
            val leftContact = 1f - leftToeOff
            val rightContact = 1f - rightToeOff
            drawFootContact(leftAnkleX - 2f * scale, ground - 1f * scale, 40f * scale, leftContact)
            drawFootContact(rightAnkleX + 2f * scale, ground - 1f * scale, 40f * scale, rightContact)
            // Toe-off rolls the shoe forward as the heel leaves the floor;
            // stance shoes remain level and their sole stays aligned to contact.
            val leftRoll = if (leftFootLiftForRig > 0.5f) {
                leftToeOff * (if (leftSwing >= 0f) 13f else -9f)
            } else 0f
            val rightRoll = if (rightFootLiftForRig > 0.5f) {
                rightToeOff * (if (rightSwing >= 0f) 13f else -9f)
            } else 0f
            canvas.save()
            // A descending foot briefly raises its toe around the heel before contact.
            // Once the heel-strike phase ends, retain the existing toe-pivot push-off.
            val leftHeelStrike = jointFrame?.leftHeelStrike ?: 0f
            if (leftHeelStrike > 0.01f) {
                canvas.rotate(6f * leftHeelStrike, leftAnkleX + 18f * scale, ground - 1f * scale)
            } else {
                canvas.rotate(-kotlin.math.abs(leftRoll), leftAnkleX - 22f * scale, ground - 1f * scale)
            }
            canvas.drawRoundRect(RectF(leftAnkleX - 22f * scale, leftAnkleY - 6f * scale, leftAnkleX + 18f * scale, leftAnkleY + 12f * scale), 9f, 9f, paint)
            paint.color = 0x55FFFFFF
            canvas.drawRoundRect(RectF(leftAnkleX + 5f * scale, leftAnkleY - 3f * scale, leftAnkleX + 14f * scale, leftAnkleY + 3f * scale), 3f, 3f, paint)
            canvas.restore()
            paint.color = palette[4]
            canvas.save()
            val rightHeelStrike = jointFrame?.rightHeelStrike ?: 0f
            if (rightHeelStrike > 0.01f) {
                canvas.rotate(-6f * rightHeelStrike, rightAnkleX - 18f * scale, ground - 1f * scale)
            } else {
                canvas.rotate(kotlin.math.abs(rightRoll), rightAnkleX + 22f * scale, ground - 1f * scale)
            }
            canvas.drawRoundRect(RectF(rightAnkleX - 18f * scale, rightAnkleY - 6f * scale, rightAnkleX + 22f * scale, rightAnkleY + 12f * scale), 9f, 9f, paint)
            paint.color = 0x55FFFFFF
            canvas.drawRoundRect(RectF(rightAnkleX - 14f * scale, rightAnkleY - 3f * scale, rightAnkleX - 5f * scale, rightAnkleY + 3f * scale), 3f, 3f, paint)
            canvas.restore()
        }

        canvas.restore()

        // Rotate the complete upper-body rig around the hips so torso, shoulders,
        // articulated arms, held props and head share one coherent lean.
        canvas.save()
        canvas.rotate((lean * 0.16f).coerceIn(-2.5f, 2.5f) + turnAngle, cx, hip)
        paint.color = palette[0]
        val torso = Path().apply {
            moveTo(cx - 52f * scale * shoulderScale + lean, shoulder + bob)
            quadTo(cx + lean, bodyTop + 18f * scale + bob, cx + 52f * scale * shoulderScale + lean, shoulder + bob)
            lineTo(cx + 38f * scale * shoulderScale, hip)
            lineTo(cx - 38f * scale * shoulderScale, hip)
            close()
        }
        canvas.drawPath(torso, paint)

        paint.color = palette[1]
        paint.strokeWidth = 18f * scale * limbScale
        val leftShoulderX = cx - 44f * scale * shoulderScale * shoulderPivotScale + lean
        val rightShoulderX = cx + 44f * scale * shoulderScale * shoulderPivotScale + lean
        val shoulderY = shoulder + bob
        val loadPrompt = (scene.narration + " " + scene.actionDescription + " " +
            scene.objectDescriptions.joinToString(" ")).lowercase()
        val heavyLoad = listOf("heavy", "heavy box", "heavy bag", "large crate", "भारी", "वजनदार")
            .any(loadPrompt::contains)
        val interactionHold = action in setOf(26, 70, 71, 72)
        val loadStrength = if (!interactionHold) 0f else if (heavyLoad) 1f else 0.58f
        val liftStrain = when (action) {
            70 -> ((t - 0.24f) / 0.40f).coerceIn(0f, 1f)
            71 -> 1f - ((t - 0.84f) / 0.16f).coerceIn(0f, 1f)
            else -> 1f
        }.coerceIn(0f, 1f) * loadStrength
        val preparedArmJoints = samplePreparedJoints(preparedJointFrames, t)
        fun drawArticulatedArm(sx: Float, sy: Float, ex: Float, ey: Float, preparedElbow: Pair<Float, Float>? = null) {
            val dx = ex - sx
            val dy = ey - sy
            val targetLength = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val side = if (ex < cx) -1f else 1f
            // Two-bone inverse kinematics keeps upper arm and forearm
            // connected with stable proportions while the wrist follows
            // the animated target. This avoids a sliding, stretched elbow.
            val upperLength = targetLength * 0.54f * upperArmLengthScale
            val lowerLength = targetLength * 0.46f * forearmLengthScale
            val maxReach = upperLength + lowerLength - 0.5f * scale
            val minReach = abs(upperLength - lowerLength) + 0.5f * scale
            val solvedLength = targetLength.coerceIn(minReach, maxReach.coerceAtLeast(minReach + 0.1f))
            val ux = dx / targetLength
            val uy = dy / targetLength
            val along = ((upperLength * upperLength - lowerLength * lowerLength +
                solvedLength * solvedLength) / (2f * solvedLength)).coerceIn(0f, upperLength)
            val perpendicular = kotlin.math.sqrt((upperLength * upperLength - along * along).coerceAtLeast(0f))
            val bendSide = side * elbowBendScale * (1f + liftStrain * 0.12f)
            val elbowX = preparedElbow?.first ?: (sx + ux * along - uy * perpendicular * bendSide)
            val elbowY = preparedElbow?.second ?: (sy + uy * along + ux * perpendicular * bendSide)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (18f + 1.8f * liftStrain) * scale * limbScale
            canvas.drawLine(sx, sy, elbowX, elbowY, paint)
            canvas.drawLine(elbowX, elbowY, ex, ey, paint)
            // Articulated joints get a small rounded cap and a lighter tendon
            // highlight so the elbow reads as a bend instead of a single tube.
            canvas.drawCircle(sx, sy, 10f * scale, paint)
            canvas.drawCircle(elbowX, elbowY, 8.5f * scale, paint)
            canvas.drawCircle(ex, ey, 8f * scale, paint)
            val jointColor = paint.color
            paint.color = 0x44FFFFFF
            paint.strokeWidth = 2.2f * scale
            canvas.drawLine(
                sx + (elbowX - sx) * 0.18f, sy + (elbowY - sy) * 0.18f - 3f * scale,
                sx + (elbowX - sx) * 0.72f, sy + (elbowY - sy) * 0.72f - 3f * scale, paint
            )
            canvas.drawLine(
                elbowX + (ex - elbowX) * 0.18f, elbowY + (ey - elbowY) * 0.18f - 2f * scale,
                elbowX + (ex - elbowX) * 0.72f, elbowY + (ey - elbowY) * 0.72f - 2f * scale, paint
            )
            paint.color = jointColor
            paint.strokeWidth = 18f * scale * limbScale
            if (liftStrain > 0.05f) {
                // A short wrist crease suggests the hand is bracing the load.
                val nx = -dy / targetLength
                val ny = dx / targetLength
                paint.strokeWidth = 2.8f * scale
                canvas.drawLine(ex - nx * 7f * scale, ey - ny * 7f * scale,
                    ex + nx * 7f * scale, ey + ny * 7f * scale, paint)
                paint.strokeWidth = 18f * scale * limbScale
            }
        }
        when (action) {
            4 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 66f * scale, hip - 25f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, bodyTop + 25f * scale)
            }
            5 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, bodyTop + 28f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 62f * scale, hip - 15f * scale)
            }
            6 -> {
                // Waving wrists and elbows are prepared and persisted before rendering.
                // Legacy blueprints retain the original deterministic pose as a fallback.
                val leftWaveX = preparedArmJoints?.let { cx + it.leftWristX * scale + lean }
                    ?: cx - 88f * scale
                val leftWaveY = preparedArmJoints?.let { ground + it.leftWristY * scale + bob }
                    ?: shoulderY + 55f * scale + wave * 8f
                val rightWaveX = preparedArmJoints?.let { cx + it.rightWristX * scale + lean }
                    ?: cx + 88f * scale
                val rightWaveY = preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                    ?: shoulderY + 55f * scale - wave * 8f
                drawArticulatedArm(
                    leftShoulderX, shoulderY, leftWaveX, leftWaveY,
                    preparedArmJoints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY, rightWaveX, rightWaveY,
                    preparedArmJoints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            7 -> {
                // Greeting gesture consumes the wrists and elbows saved during preparation.
                val greeting = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    greeting?.let { cx + it.leftWristX * scale + lean } ?: cx - 62f * scale,
                    greeting?.let { ground + it.leftWristY * scale + bob } ?: ground - 115f * scale,
                    greeting?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    greeting?.let { cx + it.rightWristX * scale + lean } ?: cx + 72f * scale,
                    greeting?.let { ground + it.rightWristY * scale + bob } ?: bodyTop - 28f * scale + wave * 13f,
                    greeting?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            8 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 72f * scale, hip - 4f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale, hip - 34f * scale + wave * 9f)
            }
            9 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, hip - 12f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 142f * scale, shoulderY - 44f * scale + wave * 5f)
            }
            10 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 100f * scale, bodyTop - 34f * scale + wave * 7f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 100f * scale, bodyTop - 34f * scale - wave * 7f)
            }
            11 -> {
                val gesture = if (wave >= 0f) 1f else -1f
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 94f * scale, shoulderY + 22f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + (82f + 24f * gesture) * scale, shoulderY - 24f * scale)
            }
            12 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 88f * scale, shoulderY - 34f * scale + wave * 18f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 88f * scale, shoulderY - 34f * scale - wave * 18f)
            }
            13 -> { // Reading consumes the saved two-hand book-hold pose.
                val reading = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    reading?.let { cx + it.leftWristX * scale + lean } ?: cx - 12f * scale,
                    reading?.let { ground + it.leftWristY * scale + bob } ?: shoulderY + 62f * scale,
                    reading?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    reading?.let { cx + it.rightWristX * scale + lean } ?: cx + 12f * scale,
                    reading?.let { ground + it.rightWristY * scale + bob } ?: shoulderY + 62f * scale,
                    reading?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            14 -> { // Phone call consumes the saved ear-level wrist and relaxed opposite arm.
                val phoneCall = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    phoneCall?.let { cx + it.leftWristX * scale + lean } ?: cx - 62f * scale,
                    phoneCall?.let { ground + it.leftWristY * scale + bob } ?: hip - 5f * scale,
                    phoneCall?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    phoneCall?.let { cx + it.rightWristX * scale + lean } ?: cx + 40f * scale,
                    phoneCall?.let { ground + it.rightWristY * scale + bob } ?: bodyTop + 4f * scale,
                    phoneCall?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            15 -> { // Cooking consumes the prepared stirring and supporting-hand keyframes.
                val cooking = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    cooking?.let { cx + it.leftWristX * scale + lean } ?: cx - 74f * scale,
                    cooking?.let { ground + it.leftWristY * scale + bob } ?: hip - 12f * scale,
                    cooking?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    cooking?.let { cx + it.rightWristX * scale + lean } ?: cx + 72f * scale,
                    cooking?.let { ground + it.rightWristY * scale + bob } ?: hip - 30f * scale + motion.armLift * 0.18f,
                    cooking?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            16 -> { // Gardening consumes the prepared reach toward the plant.
                val gardening = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    gardening?.let { cx + it.leftWristX * scale + lean } ?: cx - 78f * scale,
                    gardening?.let { ground + it.leftWristY * scale + bob } ?: hip + 12f * scale,
                    gardening?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    gardening?.let { cx + it.rightWristX * scale + lean } ?: cx + 68f * scale + motion.armReach * 0.12f,
                    gardening?.let { ground + it.rightWristY * scale + bob } ?: hip - 8f * scale + motion.armLift * 0.12f,
                    gardening?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            17 -> { // ball play: ready stance with arms open
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 104f * scale, shoulderY + 34f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 104f * scale, shoulderY + 34f * scale)
            }
            18 -> { // resting: relaxed arms close to the body
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, hip - 2f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, hip - 2f * scale)
            }
            19 -> { // Painting follows the prepared reach and elbow bend along the canvas path.
                val painting = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    painting?.let { cx + it.leftWristX * scale + lean } ?: cx - 70f * scale,
                    painting?.let { ground + it.leftWristY * scale + bob } ?: hip - 5f * scale,
                    painting?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    painting?.let { cx + it.rightWristX * scale + lean } ?: cx + 112f * scale + motion.armReach * 0.12f,
                    painting?.let { ground + it.rightWristY * scale + bob } ?: bodyTop + 22f * scale + motion.armLift * 0.12f,
                    painting?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            20 -> { // Cleaning follows the prepared alternating wrist and elbow sweep.
                val cleaning = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    cleaning?.let { cx + it.leftWristX * scale + lean } ?: cx - 92f * scale,
                    cleaning?.let { ground + it.leftWristY * scale + bob } ?: hip + 28f * scale + wave * 8f,
                    cleaning?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    cleaning?.let { cx + it.rightWristX * scale + lean } ?: cx + 78f * scale,
                    cleaning?.let { ground + it.rightWristY * scale + bob } ?: hip + 18f * scale - wave * 8f,
                    cleaning?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            21 -> { // exercise: repeated raised-arm movement
                val lift = abs(wave) * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, bodyTop - 10f * scale - lift)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 78f * scale, bodyTop - 10f * scale - lift)
            }
            22 -> {
                val instrumentText = (scene.narration + " " + scene.visualPrompt + " " +
                    scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
                when {
                    listOf("piano", "keyboard", "कीबोर्ड", "पियानो").any(instrumentText::contains) -> {
                        val travel = kotlin.math.sin(phase * 1.7f) * 15f * scale
                        val leftTap = abs(kotlin.math.sin(phase * 6.2f)) * 9f * scale
                        val rightTap = abs(kotlin.math.sin(phase * 6.2f + 1.4f)) * 9f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale + travel, hip + 3f * scale + leftTap)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale + travel, hip + 3f * scale + rightTap)
                    }
                    listOf("tabla", "drum", "ढोलक", "तबला").any(instrumentText::contains) -> {
                        val leftTap = abs(kotlin.math.sin(phase * 7f)) * 18f * scale
                        val rightTap = abs(kotlin.math.sin(phase * 7f + 1.8f)) * 18f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 50f * scale, hip + 18f * scale - leftTap)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 50f * scale, hip + 18f * scale - rightTap)
                    }
                    listOf("flute", "बांसुरी", "बाँसुरी").any(instrumentText::contains) -> {
                        val fingerRun = kotlin.math.sin(phase * 5f) * 7f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 76f * scale, bodyTop + 12f * scale + fingerRun)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 76f * scale, bodyTop + 12f * scale - fingerRun)
                    }
                    else -> {
                        val strum = kotlin.math.sin(phase * 5.5f) * 13f * scale
                        val fretChange = kotlin.math.sin(phase * 1.35f) * 5f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx + 62f * scale, hip - 30f * scale + fretChange)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx - 18f * scale + strum, hip + 30f * scale + strum * 0.35f)
                    }
                }
            }
            23 -> { // holding a camera up to take a photo
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, bodyTop + 10f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, bodyTop + 10f * scale)
            }
            24 -> { // selecting items while shopping
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 74f * scale, hip - 10f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 82f * scale, hip - 32f * scale + wave * 5f)
            }
            25 -> { // eating or drinking
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 72f * scale, hip - 5f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 26f * scale, bodyTop + 36f * scale)
            }
            26 -> { // carrying a box: hands meet the two side edges
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, hip - 20f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, hip - 20f * scale)
            }
            27, 62 -> { // jumping: swing both arms up during take-off, then lower on landing
                val lift = motion.footLift * 0.72f
                val landing = ((t - .82f) / .18f).coerceIn(0f, 1f)
                val armHeight = bodyTop - 18f * scale - lift + landing * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 82f * scale, armHeight + wave * 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 82f * scale, armHeight - wave * 8f * scale)
            }
            28, 61 -> { // climbing: alternate overhead hand reaches with the opposite foot
                val reachPhase = wave
                val leftReach = maxOf(0f, reachPhase)
                val rightReach = maxOf(0f, -reachPhase)
                drawArticulatedArm(leftShoulderX, shoulderY,
                    cx - (78f + leftReach * 34f) * scale,
                    bodyTop - (12f + leftReach * 76f) * scale)
                drawArticulatedArm(rightShoulderX, shoulderY,
                    cx + (78f + rightReach * 34f) * scale,
                    bodyTop - (12f + rightReach * 76f) * scale)
            }
            68 -> { // dataset approach: reach toward the target object
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 68f * scale, hip - 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 118f * scale + motion.armReach * .10f, shoulderY + 12f * scale)
            }
            69 -> { // dataset retreat: withdraw hands after contact
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 62f * scale, hip - 4f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, hip - 4f * scale)
            }
            70 -> { // reach down, grasp, then lift with the held object
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val liftProgress = raw * raw * (3f - 2f * raw)
                val handStart = ground - 36f * scale
                val handEnd = hip - 42f * scale
                val handHeight = handStart + (handEnd - handStart) * liftProgress
                // Keep both wrists aligned with the carried prop's side grips.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, handHeight)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, handHeight)
            }
            71 -> { // lower the held object to its resting surface before releasing
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val placeProgress = raw * raw * (3f - 2f * raw)
                val handStart = hip - 42f * scale
                val handEnd = ground - 36f * scale
                val handHeight = handStart + (handEnd - handStart) * placeProgress
                // The hands converge on the object's left/right edges while lowering it.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, handHeight)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, handHeight)
            }
            72 -> { // dataset hold: keep both hands in stable contact
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, hip - 24f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, hip - 24f * scale)
            }
            73 -> { // dataset pour: tilt the held container toward its target
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 68f * scale, hip - 6f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 90f * scale, shoulderY + 42f * scale + motion.armLift * .08f)
            }
            74 -> { // dataset screw: short repeated wrist/tool movement
                val twist = kotlin.math.sin(phase * 4f) * 12f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 64f * scale, hip - 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 86f * scale, hip - 42f * scale + twist)
            }
            29 -> { // Crawling: alternating forearm support and forward reach.
                val reach = wave * 22f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 92f * scale - reach, ground - 28f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale + reach, ground - 28f * scale)
            }
            30 -> { // Cycling: both hands stay on the handlebar.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, shoulderY + 32f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 78f * scale, shoulderY + 32f * scale)
            }
            31 -> { // Swimming: alternating freestyle recovery and underwater pull.
                val stroke = kotlin.math.sin(phase * 2f)
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 92f * scale, shoulderY - 68f * scale + stroke * 34f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale, shoulderY + 42f * scale - stroke * 34f * scale)
            }
            54 -> { // Rowing: hands pull toward torso then extend forward.
                val pull = (0.5f + 0.5f * wave) * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 102f * scale + pull, shoulderY + 66f * scale - pull * .45f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 102f * scale - pull, shoulderY + 66f * scale - pull * .45f)
            }
            28, 61 -> { // climbing: alternating overhead handholds and bent reaching arms
                val reach = kotlin.math.sin(phase) * 18f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, bodyTop - 48f * scale - reach)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 70f * scale, shoulderY - 8f * scale + reach)
            }
            in 27..69 -> {
                val reach = kotlin.math.sin(phase * 2f) * 25f * scale
                val joints = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    joints?.let { cx + it.leftWristX * scale + lean } ?: (cx - 70f * scale - reach),
                    joints?.let { ground + it.leftWristY * scale + bob } ?: (shoulderY + 40f * scale + abs(wave) * 10f),
                    joints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    joints?.let { cx + it.rightWristX * scale + lean } ?: (cx + 70f * scale + reach),
                    joints?.let { ground + it.rightWristY * scale + bob } ?: (shoulderY + 40f * scale - abs(wave) * 10f),
                    joints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            70, 71, 72, 73, 74 -> {
                val reach = kotlin.math.sin(phase * 2f) * 25f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 70f * scale - reach, shoulderY + 40f * scale + abs(wave) * 10f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 70f * scale + reach, shoulderY + 40f * scale - abs(wave) * 10f)
            }
            else -> {
                val armSwing = when (action) { 1 -> stride * 0.72f; 2 -> stride * 0.82f; else -> wave * 9f }
                val lift = if (action == 3) 8f else 0f
                val walkArmLift = if (action == 1 || action == 2) wave * 7f * scale else 0f
                // Arms swing opposite the legs: when the left leg advances,
                // the right arm advances, helping the gait read as balanced.
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) cx + preparedArmJoints.leftWristX * scale + lean else cx - 62f * scale + armSwing,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) ground + preparedArmJoints.leftWristY * scale + bob else ground - (118f - lift) * scale - walkArmLift,
                    if (action == 1 || action == 2) preparedArmJoints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) } else null
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) cx + preparedArmJoints.rightWristX * scale + lean else cx + 62f * scale - armSwing,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) ground + preparedArmJoints.rightWristY * scale + bob else ground - (118f - lift) * scale + walkArmLift,
                    if (action == 1 || action == 2) preparedArmJoints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) } else null
                )
            }
        }

        // The action-specific arm pose above already reaches the interaction
        // point. Drawing a second generic reach arm here created a visible
        // duplicate/third arm on many object interactions.
        val headY = bodyTop + bob * 0.45f + if (action == 4) -3f * scale else 0f
        val faceX = cx + lean * 0.35f
        // Small hand shapes make gestures readable instead of ending in blunt arm lines.
        // Hand markers use the same endpoints as the articulated arm rig.
        // Keeping left/right endpoints separate avoids floating hands on asymmetric tasks.
        val rightHandY = when (action) {
            19, 20 -> preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                ?: if (action == 19) bodyTop + 22f * scale + motion.armLift * 0.12f else hip + 18f * scale - wave * 8f * scale
            4 -> bodyTop + 25f * scale
            5 -> bodyTop + 28f * scale
            7 -> bodyTop - 28f * scale + wave * 13f * scale
            9 -> shoulderY - 44f * scale + wave * 5f * scale
            10, 12 -> bodyTop - 34f * scale
            11 -> shoulderY - 24f * scale
            13 -> shoulderY + 62f * scale
            14 -> bodyTop + 4f * scale
            15 -> hip - 30f * scale + motion.armLift * 0.18f
            16 -> hip - 8f * scale + motion.armLift * 0.12f
            17 -> shoulderY + 34f * scale
            18 -> hip - 2f * scale
            19 -> bodyTop + 22f * scale + motion.armLift * 0.12f
            20 -> hip + 18f * scale - wave * 8f * scale
            21 -> bodyTop - 10f * scale - abs(wave) * 34f * scale
            22 -> hip - 28f * scale + wave * 6f * scale
            23 -> bodyTop + 10f * scale
            24 -> hip - 32f * scale + wave * 5f * scale
            25 -> bodyTop + 36f * scale
            26 -> hip - 20f * scale
            28, 61 -> bodyTop - 48f * scale - kotlin.math.sin(phase) * 18f * scale
            70 -> {
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (ground - 36f * scale) + ((hip - 42f * scale) - (ground - 36f * scale)) * eased
            }
            71 -> {
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (hip - 42f * scale) + ((ground - 36f * scale) - (hip - 42f * scale)) * eased
            }
            72 -> hip - 24f * scale
            73 -> shoulderY + 42f * scale + motion.armLift * 0.08f
            74 -> hip - 42f * scale + kotlin.math.sin(phase * 4f) * 12f * scale
            in 27..69 -> preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                ?: (shoulderY + 40f * scale + wave * 10f * scale)
            else -> ground - 118f * scale
        }
        val leftHandY = when (action) {
            15 -> hip - 12f * scale
            16 -> hip + 12f * scale
            19 -> preparedArmJoints?.let { ground + it.leftWristY * scale + bob } ?: (hip - 5f * scale)
            20 -> preparedArmJoints?.let { ground + it.leftWristY * scale + bob } ?: (hip + 28f * scale + wave * 8f * scale)
            22 -> hip - 12f * scale
            24 -> hip - 10f * scale
            26 -> hip - 20f * scale
            70 -> rightHandY
            71 -> rightHandY
            72 -> rightHandY
            73 -> hip - 6f * scale
            74 -> hip - 8f * scale
            else -> rightHandY
        }
        val handY = rightHandY
        val leftHandX = when (action) { 6, 10, 11, 12 -> cx - 90f * scale; 13 -> cx - 12f * scale; 15 -> cx - 74f * scale; 16 -> cx - 78f * scale; 17, 21 -> cx - 104f * scale; 19, 20 -> preparedArmJoints?.let { cx + it.leftWristX * scale + lean } ?: if (action == 19) cx - 70f * scale else cx - 92f * scale; in 27..69 -> preparedArmJoints?.let { cx + it.leftWristX * scale + lean } ?: (cx - 62f * scale); 22 -> cx - 70f * scale; 23 -> cx - 34f * scale; 24 -> cx - 74f * scale; 26, 70, 71, 72 -> cx - 34f * scale; 73 -> cx - 68f * scale; 74 -> cx - 64f * scale; else -> cx - 62f * scale }
        val rightHandX = when (action) { 19, 20 -> preparedArmJoints?.let { cx + it.rightWristX * scale + lean } ?: if (action == 19) cx + 112f * scale else cx + 78f * scale; in 27..69 -> preparedArmJoints?.let { cx + it.rightWristX * scale + lean } ?: (cx + 62f * scale); 9 -> cx + 142f * scale; 10, 12 -> cx + 100f * scale; 11 -> cx + 106f * scale; 13 -> cx + 12f * scale; 14 -> cx + 40f * scale; 15 -> cx + 72f * scale; 16 -> cx + 68f * scale; 17, 21 -> cx + 104f * scale; 19 -> cx + 112f * scale; 20 -> cx + 78f * scale; 22 -> cx + 66f * scale; 23 -> cx + 34f * scale; 24 -> cx + 82f * scale; 25 -> cx + 26f * scale; 26, 70, 71, 72 -> cx + 34f * scale; 73 -> cx + 90f * scale; 74 -> cx + 86f * scale; else -> cx + 62f * scale }
        paint.color = palette[1]
        fun drawArticulatedHand(x: Float, y: Float, side: Float, isLeft: Boolean) {
            val handColor = paint.color
            val palmWidth = 12f * scale
            val palmHeight = 15f * scale
            fun gripEase(value: Float): Float {
                val v = value.coerceIn(0f, 1f)
                return v * v * (3f - 2f * v)
            }
            // Fingers close only when the wrist reaches the prop, stay curled
            // during the hold, and open again on release. This keeps the grip
            // phase synchronized with the prop's pickup/place trajectory.
            // Grip closure is read from the persisted joint-keyframe blueprint.
            val grip = if (isLeft) preparedArmJoints?.leftGrip ?: 0f else preparedArmJoints?.rightGrip ?: 0f
            val curl = when (action) {
                22 -> 0.30f + abs(kotlin.math.sin(phase * 3f)) * 0.30f
                23 -> 0.12f + grip * 0.18f
                25, 73, 74 -> 0.24f + grip * 0.52f
                15, 16, 19, 20 -> 0.18f + grip * 0.54f
                26, 70, 71, 72 -> 0.16f + grip * 0.76f
                else -> 0.20f + abs(kotlin.math.sin(phase * 1.5f + if (isLeft) 0f else 1f)) * 0.12f
            }
            canvas.drawOval(RectF(x - palmWidth, y - palmHeight, x + palmWidth, y + palmHeight), paint)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 3.2f * scale
            // Four separate finger strokes articulate from the palm; their spread
            // and curl change with the task instead of ending in a round mitten.
            for (finger in 0..3) {
                val savedSpread = if (isLeft) preparedArmJoints?.leftFingerSpread ?: 1f
                    else preparedArmJoints?.rightFingerSpread ?: 1f
                val spread = (finger - 1.5f) * 5.2f * scale * savedSpread
                val length = (13f - abs(finger - 1.5f) * 1.8f) * scale
                val fan = (finger - 1.5f) * (1f - curl) * 3.2f * scale
                val startX = x + spread * 0.52f
                val startY = y - 7f * scale
                val savedIndexX = if (isLeft) preparedArmJoints?.leftIndexTipX else preparedArmJoints?.rightIndexTipX
                val savedIndexY = if (isLeft) preparedArmJoints?.leftIndexTipY else preparedArmJoints?.rightIndexTipY
                val endX = if (finger == 3 && savedIndexX != null && savedIndexX != 0f)
                    x + side * savedIndexX * scale
                else startX + fan + side * (if (isLeft) -1f else 1f) * curl * 2.5f * scale
                val endY = if (finger == 3 && savedIndexY != null && savedIndexY != 0f)
                    y + savedIndexY * scale
                else startY - length * (1f - curl * 0.42f)
                canvas.drawLine(startX, startY, endX, endY, paint)
                canvas.drawCircle(endX, endY, 1.8f * scale, paint)
            }
            // Opposing thumb gives the hand a readable pinch/grip silhouette.
            val thumbDirection = if (isLeft) -1f else 1f
            val savedThumbReach = if (isLeft) preparedArmJoints?.leftThumbReach ?: 1f
                else preparedArmJoints?.rightThumbReach ?: 1f
            val savedThumbTipX = if (isLeft) preparedArmJoints?.leftThumbTipX else preparedArmJoints?.rightThumbTipX
            val savedThumbTipY = if (isLeft) preparedArmJoints?.leftThumbTipY else preparedArmJoints?.rightThumbTipY
            canvas.drawLine(
                x + thumbDirection * 8f * scale, y - 1f * scale,
                x + thumbDirection * (savedThumbTipX?.takeIf { it != 0f } ?: ((17f - curl * 5f) * savedThumbReach)) * scale,
                y + (savedThumbTipY?.takeIf { it != 0f } ?: 5f) * scale, paint
            )
            paint.color = handColor
        }
        drawArticulatedHand(leftHandX, leftHandY, -1f, true)
        drawArticulatedHand(rightHandX, rightHandY, 1f, false)

        // Draw the key prop at the point of interaction so the action reads clearly,
        // rather than showing a generic pose with no visible object being used.
        val propPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (action) {
            15 -> { // cooking: pot and moving spoon
                propPaint.color = 0xFF626D76.toInt()
                canvas.drawRoundRect(RectF(cx - 76f * scale, hip + 8f * scale, cx + 76f * scale, hip + 66f * scale), 12f, 12f, propPaint)
                propPaint.color = 0xFFB7C5C9.toInt()
                canvas.drawRect(cx - 84f * scale, hip + 4f * scale, cx + 84f * scale, hip + 14f * scale, propPaint)
                propPaint.strokeWidth = 5f * scale
                canvas.drawLine(rightHandX, handY, cx + 24f * scale + wave * 10f, hip + 12f * scale, propPaint)
            }
            16, 66 -> { // gardening / sowing: visible plant and soil bed
                propPaint.color = 0xFF79553B.toInt()
                canvas.drawRoundRect(RectF(cx + 48f * scale, ground - 58f * scale, cx + 164f * scale, ground - 8f * scale), 12f, 12f, propPaint)
                propPaint.color = 0xFF4F9A58.toInt()
                canvas.drawLine(cx + 104f * scale, ground - 42f * scale, cx + 104f * scale, ground - 128f * scale, propPaint)
                canvas.drawOval(RectF(cx + 62f * scale, ground - 126f * scale, cx + 108f * scale, ground - 98f * scale), propPaint)
                canvas.drawOval(RectF(cx + 102f * scale, ground - 110f * scale, cx + 148f * scale, ground - 82f * scale), propPaint)
            }
            17, 37 -> { // ball play / kicking: ball visibly moves through the action
                propPaint.color = 0xFFF0F1E9.toInt()
                val ballX = cx + 116f * scale + wave * 42f * scale
                val ballY = ground - 42f * scale - abs(wave) * 22f * scale
                canvas.drawCircle(ballX, ballY, 27f * scale, propPaint)
                propPaint.color = 0xFF35414A.toInt()
                canvas.drawCircle(ballX, ballY, 10f * scale, propPaint)
            }
            19 -> { // painting: canvas in front of the reaching hand
                propPaint.color = 0xFF8C6649.toInt()
                canvas.drawRect(cx + 112f * scale, bodyTop - 8f * scale, cx + 124f * scale, ground, propPaint)
                canvas.drawRect(cx + 72f * scale, bodyTop + 22f * scale, cx + 164f * scale, bodyTop + 116f * scale, propPaint)
                propPaint.color = 0xFFFFE4B2.toInt()
                canvas.drawRect(cx + 80f * scale, bodyTop + 30f * scale, cx + 156f * scale, bodyTop + 108f * scale, propPaint)
                propPaint.color = 0xFF4C9B79.toInt()
                canvas.drawCircle(cx + 112f * scale + wave * 8f, bodyTop + 72f * scale, 18f * scale, propPaint)
            }
            20, 65 -> { // sweeping: broom follows the hand in a visible floor stroke
                propPaint.color = 0xFF9A7048.toInt()
                propPaint.strokeWidth = 8f * scale
                canvas.drawLine(rightHandX, handY, rightHandX + 30f * scale, ground - 24f * scale, propPaint)
                propPaint.color = 0xFFC49A5B.toInt()
                canvas.drawLine(rightHandX - 5f * scale, ground - 22f * scale, rightHandX + 68f * scale + wave * 18f, ground - 22f * scale, propPaint)
            }
            22 -> {
                val instrumentText = (scene.narration + " " + scene.visualPrompt + " " +
                    scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
                when {
                    listOf("piano", "keyboard", "कीबोर्ड", "पियानो").any(instrumentText::contains) -> {
                        propPaint.color = 0xFF49382F.toInt()
                        canvas.drawRoundRect(RectF(cx - 112f * scale, hip + 8f * scale, cx + 112f * scale, hip + 64f * scale), 7f, 7f, propPaint)
                        propPaint.color = 0xFFF4F0E7.toInt()
                        repeat(14) { key ->
                            val x = cx - 104f * scale + key * 15f * scale
                            val press = if (key % 2 == 0) abs(kotlin.math.sin(phase * 6.2f)) else abs(kotlin.math.sin(phase * 6.2f + 1.4f))
                            canvas.drawRect(x, hip + 13f * scale + press * 5f * scale, x + 13f * scale, hip + 59f * scale, propPaint)
                        }
                        propPaint.color = 0xFF25252A.toInt()
                        repeat(10) { key ->
                            if (key % 3 != 2) {
                                val x = cx - 96f * scale + key * 15f * scale
                                canvas.drawRoundRect(RectF(x, hip + 12f * scale, x + 8f * scale, hip + 40f * scale), 2f, 2f, propPaint)
                            }
                        }
                    }
                    listOf("tabla", "drum", "ढोलक", "तबला").any(instrumentText::contains) -> {
                        propPaint.color = 0xFF9B633B.toInt()
                        canvas.drawOval(RectF(cx - 100f * scale, hip + 12f * scale, cx - 8f * scale, hip + 72f * scale), propPaint)
                        canvas.drawOval(RectF(cx + 8f * scale, hip + 4f * scale, cx + 104f * scale, hip + 72f * scale), propPaint)
                        propPaint.color = 0xFFE8D9B8.toInt()
                        canvas.drawOval(RectF(cx - 91f * scale, hip + 17f * scale, cx - 17f * scale, hip + 49f * scale), propPaint)
                        canvas.drawOval(RectF(cx + 18f * scale, hip + 10f * scale, cx + 94f * scale, hip + 47f * scale), propPaint)
                        propPaint.color = 0xFF49352B.toInt()
                        canvas.drawCircle(cx - 54f * scale, hip + 33f * scale, 10f * scale, propPaint)
                        canvas.drawCircle(cx + 56f * scale, hip + 28f * scale, 10f * scale, propPaint)
                        propPaint.color = 0x88FFFFFF.toInt()
                        propPaint.strokeWidth = 3f * scale
                        canvas.drawCircle(cx - 54f * scale, hip + 33f * scale, 16f * scale + abs(kotlin.math.sin(phase * 7f)) * 5f * scale, propPaint)
                        canvas.drawCircle(cx + 56f * scale, hip + 28f * scale, 16f * scale + abs(kotlin.math.sin(phase * 7f + 1.8f)) * 5f * scale, propPaint)
                    }
                    listOf("flute", "बांसुरी", "बाँसुरी").any(instrumentText::contains) -> {
                        propPaint.color = 0xFFB88B4B.toInt()
                        propPaint.strokeWidth = 13f * scale
                        canvas.drawLine(cx - 92f * scale, bodyTop + 18f * scale, cx + 92f * scale, bodyTop + 18f * scale, propPaint)
                        propPaint.color = 0xFF342A20.toInt()
                        repeat(7) { hole ->
                            val x = cx - 66f * scale + hole * 22f * scale
                            val covered = abs(kotlin.math.sin(phase * 5f + hole * 0.7f)) > 0.48f
                            if (!covered) canvas.drawCircle(x, bodyTop + 18f * scale, 3.2f * scale, propPaint)
                        }
                    }
                    else -> {
                        propPaint.color = 0xFFB87843.toInt()
                        canvas.drawOval(RectF(cx - 58f * scale, hip - 10f * scale, cx + 28f * scale, hip + 84f * scale), propPaint)
                        propPaint.color = 0xFF70452F.toInt()
                        canvas.drawRoundRect(RectF(cx - 4f * scale, hip - 42f * scale, cx + 102f * scale, hip - 18f * scale), 8f, 8f, propPaint)
                        propPaint.color = 0xFFFFD9A2.toInt()
                        canvas.drawCircle(cx - 16f * scale, hip + 34f * scale, 12f * scale, propPaint)
                        propPaint.color = 0xFFEAD7B5.toInt()
                        propPaint.strokeWidth = 1.4f * scale
                        repeat(6) { string ->
                            val sx = cx - 18f * scale + string * 2.2f * scale
                            canvas.drawLine(sx, hip - 4f * scale, cx + 96f * scale, hip - 30f * scale + string * 1.7f * scale, propPaint)
                        }
                        val strum = kotlin.math.sin(phase * 5.5f) * 13f * scale
                        propPaint.color = 0xAAFFF0C8.toInt()
                        propPaint.strokeWidth = 3f * scale
                        canvas.drawLine(cx - 31f * scale + strum, hip + 12f * scale, cx - 5f * scale + strum, hip + 54f * scale, propPaint)
                    }
                }
            }
            23 -> { // photography: camera is held at eye level
                propPaint.color = 0xFF343A43.toInt()
                canvas.drawRoundRect(RectF(cx - 48f * scale, bodyTop - 4f * scale, cx + 48f * scale, bodyTop + 54f * scale), 10f, 10f, propPaint)
                propPaint.color = 0xFF8BC6D2.toInt()
                canvas.drawCircle(cx, bodyTop + 25f * scale, 18f * scale, propPaint)
            }
            25 -> { // eating/drinking: cup raised toward the mouth
                propPaint.color = 0xFFE7E5D9.toInt()
                canvas.drawRoundRect(RectF(rightHandX - 14f * scale, handY - 24f * scale, rightHandX + 16f * scale, handY + 18f * scale), 5f, 5f, propPaint)
                propPaint.color = 0xFFB87948.toInt()
                canvas.drawRect(rightHandX - 10f * scale, handY - 5f * scale, rightHandX + 12f * scale, handY + 12f * scale, propPaint)
            }
            26 -> { // use the storyboard prop when present; otherwise draw a box fallback
                if (scene.objectDescriptions.isEmpty()) {
                    propPaint.color = 0xFFB98755.toInt()
                    canvas.drawRect(cx - 54f * scale, hip - 20f * scale, cx + 54f * scale, hip + 76f * scale, propPaint)
                    propPaint.color = 0xFFD8B27C.toInt()
                    canvas.drawLine(cx, hip - 20f * scale, cx, hip + 76f * scale, propPaint)
                }
            }
            48 -> { // typing: keyboard beneath the hands
                propPaint.color = 0xFF343A43.toInt()
                canvas.drawRoundRect(RectF(cx - 88f * scale, hip + 28f * scale, cx + 88f * scale, hip + 62f * scale), 6f, 6f, propPaint)
                propPaint.color = 0xFFE7E9E7.toInt()
                for (key in 0..9) canvas.drawRect(cx - 78f * scale + key * 16f * scale, hip + 34f * scale, cx - 66f * scale + key * 16f * scale, hip + 43f * scale, propPaint)
            }
            49, 50, 51, 52 -> { // chopping, hammering, sawing, digging: show the tool/work surface
                propPaint.color = 0xFF8B6243.toInt()
                canvas.drawRoundRect(RectF(cx + 52f * scale, ground - 68f * scale, cx + 174f * scale, ground - 12f * scale), 8f, 8f, propPaint)
                propPaint.color = 0xFFB9C2C4.toInt()
                propPaint.strokeWidth = 9f * scale
                canvas.drawLine(rightHandX, handY, cx + 118f * scale + wave * 12f, ground - 88f * scale, propPaint)
            }
            67 -> { // fishing: rod, line and water catch point
                propPaint.color = 0xFF8A6445.toInt()
                propPaint.strokeWidth = 7f * scale
                canvas.drawLine(rightHandX, handY, cx + 176f * scale, ground - 210f * scale, propPaint)
                propPaint.strokeWidth = 2f * scale
                canvas.drawLine(cx + 176f * scale, ground - 210f * scale, cx + 188f * scale, ground - 12f * scale, propPaint)
            }
        }

        // Finger curl follows the grasp/release phases: close on pickup, stay
        // wrapped while carrying, then open only after the object is set down.
        if (action in setOf(26, 70, 71, 72)) {
            fun smoothGrip(value: Float): Float {
                val v = value.coerceIn(0f, 1f)
                return v * v * (3f - 2f * v)
            }
            val grip = when (action) {
                70 -> smoothGrip((t - 0.18f) / 0.20f)
                71 -> 1f - smoothGrip((t - 0.86f) / 0.12f)
                else -> 1f
            }
            propPaint.color = palette[1]
            propPaint.strokeWidth = 4.2f * scale
            propPaint.strokeCap = Paint.Cap.ROUND
            val curl = 7f * scale * grip
            for (finger in 0..2) {
                val offsetY = (finger - 1) * 6f * scale
                canvas.drawLine(cx - 34f * scale, leftHandY + offsetY,
                    cx - (25f - curl) * scale, leftHandY + offsetY + 2f * scale, propPaint)
                canvas.drawLine(cx + 34f * scale, rightHandY + offsetY,
                    cx + (25f - curl) * scale, rightHandY + offsetY + 2f * scale, propPaint)
            }
            // Thumbs oppose the fingers to visibly pinch the two side edges.
            canvas.drawLine(cx - 34f * scale, leftHandY - 5f * scale,
                cx - (25f - curl) * scale, leftHandY + 5f * scale, propPaint)
            canvas.drawLine(cx + 34f * scale, rightHandY - 5f * scale,
                cx + (25f - curl) * scale, rightHandY + 5f * scale, propPaint)
        }

        val headTilt = when (action) { in 27..74 -> wave * 3.5f;
            4, 5 -> -5f + wave * 2f
            6, 10, 12 -> wave * 4f
            7, 9, 11 -> 3f * wave
            else -> wave * 1.8f
        }
        canvas.save()
        canvas.rotate(headTilt, faceX, headY)
        // Apply the exact head-part dimensions prepared and saved before rendering.
        canvas.scale(
            savedAppearance.headWidthScale.coerceIn(0.88f, 1.12f),
            savedAppearance.headHeightScale.coerceIn(0.90f, 1.12f),
            faceX, headY
        )
        paint.color = palette[1]
        canvas.drawCircle(faceX, headY, 34f * scale, paint)
        paint.color = palette[2]
        canvas.drawArc(RectF(faceX - 37f * scale, headY - 39f * scale,
            faceX + 37f * scale, headY + 19f * scale), 180f, 180f, true, paint)

        // Random preset signatures: varied hair, glasses, facial hair, headwear and clothing.
        val archetypeIndex = preparedCharacterDesign?.hairStyle
            ?: ((scene.characterSeed and Int.MAX_VALUE) % characterArchetypes.size)
        paint.color = palette[2]
        when (archetypeIndex % 6) {
            0 -> canvas.drawOval(RectF(faceX - 43f * scale, headY - 48f * scale, faceX - 20f * scale, headY + 20f * scale), paint)
            1 -> canvas.drawOval(RectF(faceX + 20f * scale, headY - 48f * scale, faceX + 43f * scale, headY + 20f * scale), paint)
            2 -> { canvas.drawCircle(faceX - 25f * scale, headY - 25f * scale, 12f * scale, paint); canvas.drawCircle(faceX + 25f * scale, headY - 25f * scale, 12f * scale, paint) }
            3 -> canvas.drawRoundRect(RectF(faceX - 40f * scale, headY - 49f * scale, faceX + 40f * scale, headY - 25f * scale), 14f, 14f, paint)
            4 -> { canvas.drawOval(RectF(faceX - 42f * scale, headY - 47f * scale, faceX + 42f * scale, headY - 24f * scale), paint); canvas.drawCircle(faceX, headY - 43f * scale, 12f * scale, paint) }
            else -> canvas.drawArc(RectF(faceX - 43f * scale, headY - 52f * scale, faceX + 43f * scale, headY + 8f * scale), 180f, 180f, true, paint)
        }
        if (archetypeIndex % 5 == 1 || archetypeIndex % 5 == 3) {
            paint.color = 0xFF242A32.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * scale
            canvas.drawCircle(faceX - 12f * scale, headY + 2f * scale, 8f * scale, paint)
            canvas.drawCircle(faceX + 12f * scale, headY + 2f * scale, 8f * scale, paint)
            canvas.drawLine(faceX - 4f * scale, headY + 2f * scale, faceX + 4f * scale, headY + 2f * scale, paint)
            paint.style = Paint.Style.FILL
        }
        if (archetypeIndex % 4 == 2) {
            paint.color = palette[2]
            canvas.drawArc(RectF(faceX - 15f * scale, headY + 13f * scale, faceX + 15f * scale, headY + 34f * scale), 0f, 180f, true, paint)
        }
        paint.color = palette[1]
        if (archetypeIndex % 3 == 0) canvas.drawCircle(faceX + 30f * scale, headY + 23f * scale, 5f * scale, paint)
        paint.color = palette[4]
        if (archetypeIndex % 4 == 1) canvas.drawLine(cx - 24f * scale, bodyTop + 65f * scale, cx + 24f * scale, bodyTop + 65f * scale, paint)
        else if (archetypeIndex % 4 == 3) canvas.drawCircle(cx, bodyTop + 86f * scale, 7f * scale, paint)
        CharacterDesignLibrary.drawDetails(canvas, paint, characterDesign, faceX, headY, shoulderY, hip, scale)

        // Periodic natural blink; emotion changes the brows and mouth.
        val blinkPhase = (t * 2.35f + (scene.id % 7) * 0.13f) % 1f
        val blinking = blinkPhase in 0.91f..0.97f
        paint.color = 0xFF2A211E.toInt()
        paint.strokeWidth = 3f * scale
        paint.strokeCap = Paint.Cap.ROUND
        if (blinking) {
            canvas.drawLine(faceX - 17f * scale, headY + 3f * scale, faceX - 7f * scale, headY + 3f * scale, paint)
            canvas.drawLine(faceX + 7f * scale, headY + 3f * scale, faceX + 17f * scale, headY + 3f * scale, paint)
        } else {
            canvas.drawCircle(faceX - 12f * scale, headY + 2f * scale, 3.8f * scale, paint)
            canvas.drawCircle(faceX + 12f * scale, headY + 2f * scale, 3.8f * scale, paint)
        }
        paint.color = 0xFF4D302A.toInt()
        paint.strokeWidth = 2.7f * scale
        when (action) {
            4, 5 -> {
                canvas.drawLine(faceX - 18f * scale, headY - 9f * scale, faceX - 7f * scale, headY - 12f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 12f * scale, faceX + 18f * scale, headY - 9f * scale, paint)
            }
            6, 10 -> {
                canvas.drawLine(faceX - 18f * scale, headY - 12f * scale, faceX - 7f * scale, headY - 9f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 9f * scale, faceX + 18f * scale, headY - 12f * scale, paint)
            }
            else -> {
                canvas.drawLine(faceX - 18f * scale, headY - 10f * scale, faceX - 7f * scale, headY - 10f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 10f * scale, faceX + 18f * scale, headY - 10f * scale, paint)
            }
        }
        paint.color = 0xFF704B3B.toInt()
        paint.strokeWidth = 2.5f * scale
        if (action == 5) {
            canvas.drawArc(RectF(faceX - 7f * scale, headY + 15f * scale, faceX + 7f * scale, headY + 28f * scale), 180f, 180f, false, paint)
        } else if (action == 6 || action == 10) {
            canvas.drawArc(RectF(faceX - 12f * scale, headY + 8f * scale, faceX + 12f * scale, headY + 26f * scale), 5f, 170f, false, paint)
        } else {
            canvas.drawLine(faceX - 6f * scale, headY + 20f * scale, faceX + 6f * scale, headY + 20f * scale, paint)
        }
        canvas.restore()
        if (action == 5) {
            paint.color = 0xFF75CDEB.toInt()
            canvas.drawCircle(cx + 23f * scale, headY + 12f * scale + abs(fastWave) * 7f, 4f * scale, paint)
        } else if (action == 6) {
            paint.color = 0xFF59372F.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * scale
            canvas.drawArc(RectF(cx - 12f * scale, headY + 8f * scale, cx + 12f * scale, headY + 25f * scale), 5f, 170f, false, paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restore()
        canvas.restore()
    }

    /**
     * Adds independently moving foreground detail to create a lightweight 2.5D
     * depth cue without retaining extra bitmaps or loading external assets.
     */

    private fun drawStickFigure(c: Canvas, cx: Float, ground: Float, scale: Float, t: Float, action: Int, p: Paint) {
        val headY = ground - 220f * scale
        val shoulderY = ground - 175f * scale
        val hipY = ground - 82f * scale
        val swing = if (action == 1 || action == 2) kotlin.math.sin(t * 6.28f) * 28f * scale else 0f
        p.color = 0xFF202020.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 12f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawCircle(cx, headY, 31f * scale, p)
        c.drawLine(cx, headY + 32f * scale, cx, hipY, p)
        c.drawLine(cx, shoulderY, cx - 58f * scale - swing, ground - 112f * scale, p)
        c.drawLine(cx, shoulderY, cx + 58f * scale + swing, ground - 112f * scale, p)
        c.drawLine(cx, hipY, cx - 34f * scale + swing, ground - 5f, p)
        c.drawLine(cx, hipY, cx + 34f * scale - swing, ground - 5f, p)
        p.style = Paint.Style.FILL
    }

    private fun applyStyleTreatment(c: Canvas, w: Int, h: Int, style: IllustrationStyle) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            IllustrationStyle.STICK_FIGURE -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55202020
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.COMIC -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33501818
                for (y in 30..h step 34) for (x in 30..w step 34) c.drawCircle(x.toFloat(), y.toFloat(), 2.2f, p)
                p.color = 0xFF202020.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 9f
                c.drawRect(5f, 5f, w - 5f, h - 5f, p)
            }
            IllustrationStyle.PAPER_CUTOUT -> {
                p.color = 0x22F7DDAA
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x44FFFFFF
                for (y in 0..h step 90) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 3f, p)
            }
            IllustrationStyle.PIXEL_ART -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x22404040
                for (y in 0..h step 24) for (x in 0..w step 24) c.drawRect(x.toFloat(), y.toFloat(), x + 1.5f, y + 1.5f, p)
            }
            IllustrationStyle.SKETCH -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33402020
                p.strokeWidth = 2f
                for (i in -h..w step 48) c.drawLine(i.toFloat(), 0f, i + h.toFloat(), h.toFloat(), p)
                p.color = 0xFF252525.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(8f, 8f, w - 8f, h - 8f, p)
            }
            IllustrationStyle.FLAT_VECTOR -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            IllustrationStyle.STORYBOOK -> {
                p.color = 0x18FFE6B5
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33FFF8E8
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 28f, 28f, p)
            }
            IllustrationStyle.WATERCOLOR -> {
                p.color = 0x22FFF5E8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val colors = intArrayOf(0x22E7A7A0, 0x225E9EC4, 0x22E9D28A, 0x2268A98B)
                for (i in 0 until 34) {
                    p.color = colors[i % colors.size]
                    val x = ((i * 137) % w).toFloat()
                    val y = ((i * 251) % h).toFloat()
                    val radius = 28f + (i % 5) * 13f
                    c.drawCircle(x, y, radius, p)
                }
            }
            IllustrationStyle.CLAY_3D -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33805A48
                for (i in 0..9) c.drawOval(RectF(45f + i * 65f, 1080f + (i % 3) * 24f, 110f + i * 65f, 1098f + (i % 3) * 24f), p)
                p.color = 0x44FFFFFF
                c.drawRoundRect(RectF(24f, 24f, w - 24f, h - 24f), 42f, 42f, p)
            }
            IllustrationStyle.NEON -> {
                p.color = 0xDD080D25.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0xFF28E8F0.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3f
                for (x in 0..w step 60) c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), p)
                for (y in 0..h step 60) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p)
                p.color = 0x88FF4FD8.toInt()
                p.strokeWidth = 7f
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 24f, 24f, p)
            }
            IllustrationStyle.CHALKBOARD -> {
                p.color = 0xCC142D29.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55FFFFFF
                p.strokeWidth = 2f
                for (i in 0..110) {
                    val x = ((i * 71) % w).toFloat()
                    val y = ((i * 113) % h).toFloat()
                    c.drawLine(x, y, x + 18f, y + 2f, p)
                }
                p.color = 0xAAE8E3C8.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.ANIME -> {
                p.color = 0x18F8D8FF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33FFFFFF
                p.strokeWidth = 7f
                for (i in 0..13) {
                    val x = w * 0.5f + (i - 6) * 82f
                    c.drawLine(w * 0.5f, h * 0.42f, x, if (i % 2 == 0) 0f else h.toFloat(), p)
                }
                p.color = 0xFF29233A.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(6f, 6f, w - 6f, h - 6f, p)
            }
            IllustrationStyle.BLUEPRINT -> {
                p.color = 0xEE123B69.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x557FE8FF
                p.strokeWidth = 2f
                for (x in 0..w step 40) c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), p)
                for (y in 0..h step 40) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p)
                p.color = 0xAAE6F8FF.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 4f
                c.drawRect(18f, 18f, w - 18f, h - 18f, p)
            }
            IllustrationStyle.STAINED_GLASS -> {
                p.color = 0x22505070
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val glass = intArrayOf(0x3355C7D9, 0x33E8A65A, 0x338D72C5, 0x336DBB83)
                for (i in 0..17) {
                    val x = (i % 3) * 240f
                    val y = (i / 3) * 214f
                    val path = Path().apply { moveTo(x, y); lineTo(x + 240f, y + 35f); lineTo(x + 155f, y + 214f); lineTo(x + 22f, y + 185f); close() }
                    p.color = glass[i % glass.size]
                    c.drawPath(path, p)
                    p.color = 0xAA18202C.toInt()
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 5f
                    c.drawPath(path, p)
                    p.style = Paint.Style.FILL
                }
            }
            IllustrationStyle.VINTAGE_POSTER -> {
                p.color = 0x44D9A86C
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x667C3F2B
                p.style = Paint.Style.STROKE
                p.strokeWidth = 12f
                c.drawRect(22f, 22f, w - 22f, h - 22f, p)
                p.color = 0x33F7E3B4
                for (y in 40..h step 18) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 1f, p)
            }
            IllustrationStyle.LOW_POLY -> {
                val shades = intArrayOf(0x2258A6A0, 0x22E2A66F, 0x225D729D, 0x22D5C58A)
                for (i in 0..25) {
                    val x = ((i * 149) % w).toFloat()
                    val y = ((i * 233) % h).toFloat()
                    val path = Path().apply { moveTo(x, y); lineTo(x + 110f, y + 35f); lineTo(x + 38f, y + 145f); close() }
                    p.color = shades[i % shades.size]
                    c.drawPath(path, p)
                }
            }
            IllustrationStyle.MOSAIC -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val tiles = intArrayOf(0x2259B6B0, 0x22E6A36B, 0x226A78B8, 0x22E5D17C)
                for (y in 0 until h step 72) for (x in 0 until w step 72) {
                    p.color = tiles[((x / 72 + y / 72) % tiles.size)]
                    c.drawRect(x + 3f, y + 3f, x + 68f, y + 68f, p)
                }
            }
            IllustrationStyle.INK_WASH -> {
                p.color = 0x22F2F0E8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33404448
                for (i in 0..28) {
                    val x = ((i * 97) % w).toFloat()
                    val y = ((i * 173) % h).toFloat()
                    c.drawOval(RectF(x - 35f, y - 75f, x + 35f, y + 75f), p)
                }
            }
            IllustrationStyle.POP_ART -> {
                p.color = 0x22FFF000
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55303030
                for (y in 24..h step 28) for (x in 24..w step 28) c.drawCircle(x.toFloat(), y.toFloat(), 3.2f, p)
                p.color = 0xFF202020.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 12f
                c.drawRect(8f, 8f, w - 8f, h - 8f, p)
            }
            IllustrationStyle.UKIYO_E -> {
                p.color = 0x22E5D3B2
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55734B3A
                p.strokeWidth = 5f
                for (i in 0..8) {
                    val y = 680f + i * 48f
                    c.drawArc(RectF(-90f, y - 65f, w + 90f, y + 65f), 190f, 160f, false, p)
                }
                p.color = 0x557A9AA5
                for (i in 0..5) c.drawCircle(90f + i * 110f, 240f + (i % 2) * 65f, 42f, p)
            }
            IllustrationStyle.ORIGAMI -> {
                val folds = intArrayOf(0x22E9A66A, 0x225D9CB5, 0x227EAD83, 0x22B68ABF)
                for (i in 0..15) {
                    val x = ((i * 151) % w).toFloat()
                    val y = ((i * 227) % h).toFloat()
                    val path = Path().apply { moveTo(x, y); lineTo(x + 125f, y + 18f); lineTo(x + 62f, y + 142f); close() }
                    p.color = folds[i % folds.size]
                    c.drawPath(path, p)
                    p.color = 0x44FFFFFF
                    c.drawLine(x, y, x + 62f, y + 142f, p)
                }
            }
            IllustrationStyle.LINOCUT -> {
                p.color = 0x22F5E7CC
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x44613B32
                p.strokeWidth = 3f
                for (i in -h..w step 22) c.drawLine(i.toFloat(), 0f, i + h.toFloat(), h.toFloat(), p)
                p.color = 0xFF3B302B.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 8f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.PASTEL -> {
                p.color = 0x22F5C7D8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val pastel = intArrayOf(0x22F7B8C8, 0x22B9DCE8, 0x22F6E2A6, 0x22C8B8E8)
                for (i in 0..24) {
                    p.color = pastel[i % pastel.size]
                    val x = ((i * 113) % w).toFloat()
                    val y = ((i * 197) % h).toFloat()
                    c.drawCircle(x, y, 34f + (i % 4) * 13f, p)
                }
            }
            IllustrationStyle.NEWSPAPER -> {
                p.color = 0x22E8E1D0
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55413B34
                for (y in 90..h step 34) {
                    c.drawRect(38f, y.toFloat(), w - 38f, y + 2f, p)
                    c.drawRect(38f, y + 8f, w * 0.72f, y + 10f, p)
                }
                p.color = 0xAA292929.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 6f
                c.drawRect(20f, 20f, w - 20f, h - 20f, p)
            }
            IllustrationStyle.SYNTHWAVE -> {
                p.color = 0xEE17102F.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x88FF65D4.toInt()
                c.drawCircle(w * 0.5f, h * 0.34f, 150f, p)
                p.color = 0xAA1B163C.toInt()
                for (y in 780..h step 26) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 5f, p)
                p.color = 0xFF42E8E0.toInt()
                p.strokeWidth = 3f
                for (x in 0..w step 48) c.drawLine(x.toFloat(), 760f, w * 0.5f, h.toFloat(), p)
            }
            IllustrationStyle.SILHOUETTE -> {
                p.color = 0x440D1628
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x66FFE3A0
                c.drawCircle(w * 0.76f, h * 0.22f, 112f, p)
                p.color = 0xAA101827.toInt()
                c.drawRect(0f, h * 0.84f, w.toFloat(), h.toFloat(), p)
            }
            IllustrationStyle.LINE_ART -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55402F2A
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2f
                for (i in 0..14) {
                    val x = 25f + i * 48f
                    c.drawArc(RectF(x, 180f + (i % 3) * 40f, x + 170f, 370f + (i % 3) * 40f), 190f, 150f, false, p)
                    c.drawLine(x, 600f, x + 110f, 900f, p)
                }
            }
            IllustrationStyle.GEOMETRIC -> {
                val shapes = intArrayOf(0x22E26C5A, 0x22569FC2, 0x22E4C65B, 0x2273A77D)
                for (i in 0..27) {
                    p.color = shapes[i % shapes.size]
                    val x = ((i * 89) % w).toFloat()
                    val y = ((i * 167) % h).toFloat()
                    when (i % 3) {
                        0 -> c.drawCircle(x, y, 38f + (i % 4) * 9f, p)
                        1 -> c.drawRect(x, y, x + 82f, y + 82f, p)
                        else -> {
                            val path = Path().apply { moveTo(x, y); lineTo(x + 80f, y + 30f); lineTo(x + 24f, y + 105f); close() }
                            c.drawPath(path, p)
                        }
                    }
                }
            }
            IllustrationStyle.EMBROIDERY -> {
                p.color = 0x22E9D9B7
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x556B473E
                p.strokeWidth = 4f
                p.strokeCap = Paint.Cap.ROUND
                for (y in 30..h step 38) for (x in 30..w step 38) {
                    c.drawLine(x.toFloat(), y.toFloat(), x + 13f, y + 13f, p)
                    c.drawLine(x + 13f, y.toFloat(), x.toFloat(), y + 13f, p)
                }
                p.color = 0x668A5A7B
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 20f, 20f, p)
            }
            IllustrationStyle.CRAYON -> {
                p.color = 0x22FFF2D6
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x446B4435
                p.strokeWidth = 2f
                for (i in 0..260) {
                    val x = ((i * 53) % w).toFloat()
                    val y = ((i * 97) % h).toFloat()
                    c.drawLine(x, y, x + 9f, y + 3f, p)
                }
            }
            else -> drawAdditionalStyleTreatment(c, w, h, style, p)
        }
        p.style = Paint.Style.FILL
    }

    /** 70 extra offline looks. Each preset gets its own palette, motif and density. */
    private fun drawAdditionalStyleTreatment(c: Canvas, w: Int, h: Int, style: IllustrationStyle, p: Paint) {
        val index = style.ordinal - 30
        if (index !in 0 until 70) return
        val palettes = arrayOf(
            intArrayOf(0x443B2A20, 0x44D6A85F, 0x447A3E2D, 0x44E8D8B8),
            intArrayOf(0x44304F65, 0x447FB6B2, 0x44E9B66B, 0x446A527A),
            intArrayOf(0x44E85D75, 0x4453C7B8, 0x44F1C75B, 0x444B4B86),
            intArrayOf(0x443C5875, 0x44A6C7D8, 0x44E7E3D5, 0x447B8EAA),
            intArrayOf(0x444B3430, 0x44B66C55, 0x44D9B58C, 0x445B6651),
            intArrayOf(0x443A294F, 0x44A45CA8, 0x44E68BC2, 0x4457B9C8),
            intArrayOf(0x444A5A38, 0x4485A65B, 0x44D6C47A, 0x443F806E)
        )
        val palette = palettes[index % palettes.size]
        val mode = index % 10
        p.style = Paint.Style.FILL
        p.color = palette[0]
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        when (mode) {
            0 -> { // layered ornamental arches
                for (i in 0..8) { p.color = palette[i % 4]; p.style = Paint.Style.STROKE; p.strokeWidth = 5f + i % 3
                    c.drawArc(RectF(-100f + i * 9f, 170f + i * 45f, w + 100f - i * 9f, 650f + i * 45f), 180f, 180f, false, p) }
            }
            1 -> { // woven diagonal hatch
                p.color = palette[1]; p.strokeWidth = 3f
                for (v in -h..w step (14 + index % 9)) c.drawLine(v.toFloat(), 0f, v + h.toFloat(), h.toFloat(), p)
                p.color = palette[2]; for (v in -h..w step (28 + index % 7)) c.drawLine(v.toFloat(), h.toFloat(), v + h.toFloat(), 0f, p)
            }
            2 -> { // radial rosette geometry
                val cx = w * (0.42f + (index % 4) * 0.05f); val cy = h * 0.42f
                for (i in 0..35) { p.color = palette[i % 4]; val a = i * Math.PI / 18.0; val radius = 90f + (i % 5) * 24f
                    c.drawCircle(cx + kotlin.math.cos(a).toFloat() * radius, cy + kotlin.math.sin(a).toFloat() * radius, 12f + index % 9, p) }
            }
            3 -> { // grain and stipple
                p.color = palette[1]
                for (i in 0..520) { val x = ((i * (37 + index)) % w).toFloat(); val y = ((i * (71 + index * 2)) % h).toFloat(); c.drawCircle(x, y, 1.5f + (i % 4), p) }
            }
            4 -> { // broad flowing contour bands
                p.color = palette[2]; p.style = Paint.Style.STROKE; p.strokeWidth = 9f
                for (i in 0..11) { val y = 420f + i * 58f; val path = Path().apply { moveTo(-40f, y); cubicTo(w * 0.25f, y - 90f, w * 0.65f, y + 95f, w + 40f, y - 10f) }; c.drawPath(path, p) }
            }
            5 -> { // mosaic diamonds
                for (y in -40..h step 82) for (x in -40..w step 82) { p.color = palette[((x / 82 + y / 82).absoluteValue) % 4]
                    val path = Path().apply { moveTo(x + 41f, y.toFloat()); lineTo(x + 82f, y + 41f); lineTo(x + 41f, y + 82f); lineTo(x.toFloat(), y + 41f); close() }; c.drawPath(path, p) }
            }
            6 -> { // nested geometric frames
                p.style = Paint.Style.STROKE
                for (i in 0..13) { p.color = palette[i % 4]; p.strokeWidth = 3f + i % 4
                    c.drawRoundRect(RectF(18f + i * 12f, 18f + i * 18f, w - 18f - i * 12f, h - 18f - i * 18f), 20f + i * 3f, 20f + i * 3f, p) }
            }
            7 -> { // halftone sunburst
                p.color = palette[1]; c.drawCircle(w * 0.5f, h * 0.34f, 145f + (index % 5) * 12f, p)
                p.color = palette[3]; for (i in 0..31) { val a = i * Math.PI / 16.0; c.drawLine(w * 0.5f, h * 0.34f, w * 0.5f + kotlin.math.cos(a).toFloat() * w, h * 0.34f + kotlin.math.sin(a).toFloat() * h, p) }
            }
            8 -> { // paper fiber / brush marks
                p.color = palette[2]; p.strokeWidth = 2f + index % 5
                for (i in 0..240) { val x = ((i * 43) % w).toFloat(); val y = ((i * 89) % h).toFloat(); c.drawLine(x, y, x + 18f + index % 15, y + 3f + i % 7, p) }
            }
            else -> { // layered translucent circles
                for (i in 0..46) { p.color = palette[i % 4]; val x = ((i * 97) % w).toFloat(); val y = ((i * 157) % h).toFloat(); c.drawCircle(x, y, 24f + (i % 6) * 12f, p) }
            }
        }
        p.style = Paint.Style.FILL
    }

    /** A restrained screen-space foreground layer; edge framing adds a true near plane. */
    private fun drawNearCameraDepth(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf("forest", "garden", "farm", "tree", "field", "jungle", "जंगल", "बगीचा", "खेत", "पेड़").any(prompt::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "kitchen", "कमरा", "घर", "रसोई", "कक्षा").any(prompt::contains)
        val water = listOf("river", "lake", "sea", "ocean", "beach", "नदी", "झील", "समुद्र", "तालाब").any(prompt::contains)
        val sway = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        if (nature) {
            paint.color = 0x99304F35.toInt()
            val left = Path().apply {
                moveTo(0f, height.toFloat()); lineTo(0f, height * .88f)
                quadTo(width * .06f, height * .91f + sway * 8f, width * .13f, height.toFloat()); close()
            }
            canvas.drawPath(left, paint)
            val right = Path().apply {
                moveTo(width.toFloat(), height.toFloat()); lineTo(width.toFloat(), height * .90f)
                quadTo(width * .94f, height * .92f - sway * 7f, width * .86f, height.toFloat()); close()
            }
            canvas.drawPath(right, paint)
            paint.color = 0xAA54734A.toInt()
            repeat(14) { i ->
                val x = if (i % 2 == 0) 8f + i * 4f else width - 10f - i * 4f
                val baseY = height * (.96f + (i % 3) * .008f)
                canvas.drawLine(x, baseY, x + sway * 5f, baseY - 22f - (i % 4) * 7f, paint.apply { strokeWidth = 3f })
            }
        } else if (indoor) {
            paint.color = 0x333A2C22
            canvas.drawRoundRect(RectF(width * .08f, height * .965f, width * .92f, height * 1.025f), 24f, 24f, paint)
            paint.color = 0x553D3028
            canvas.drawRect(0f, height * .988f, width.toFloat(), height.toFloat(), paint)
        } else if (water) {
            paint.color = 0x5565A7B5
            repeat(9) { i ->
                val y = height * (.91f + i * .012f)
                val x = ((i * 97f + t * 42f) % (width + 120f)) - 60f
                paint.strokeWidth = 2f + (i % 3)
                canvas.drawLine(x, y, x + 48f + (i % 4) * 12f, y, paint)
            }
        }
        paint.strokeWidth = 1f
    }

    private fun drawDepthForeground(
        canvas: Canvas, width: Int, height: Int, t: Float, narration: String, paint: Paint
    ) {
        val nature = listOf("tree", "forest", "village", "garden", "farm", "nature", "पेड़", "गाँव", "खेत")
            .any(narration::contains)
        val city = listOf("city", "street", "road", "market", "शहर", "सड़क", "बाजार")
            .any(narration::contains)

        // Soft near-camera particles move faster than the background.
        repeat(18) { i ->
            val phase = i * 67f
            val x = (phase + t * (95f + (i % 4) * 38f)) % (width + 40f) - 20f
            val y = height * (0.34f + (i % 11) * 0.052f)
            paint.color = if (i % 3 == 0) 0x44FFF0C8 else 0x22FFFFFF
            canvas.drawCircle(x, y, 2f + (i % 3), paint)
        }

        // Foreground silhouettes provide a separate depth plane and subtle parallax.
        if (nature) {
            paint.color = 0xFF183B32.toInt()
            val shift = (t * 52f) % 46f
            var x = -40f - shift
            while (x < width + 40f) {
                val sway = kotlin.math.sin(t * 6.28f + x * 0.025f) * 12f
                paint.strokeWidth = 5f
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(x, height.toFloat(), x + sway, height - 105f - (x.toInt().absoluteValue % 65), paint)
                x += 34f
            }
        } else if (city) {
            paint.color = 0x55303A43
            val shift = (t * 24f) % 120f
            var x = -100f - shift
            while (x < width + 100f) {
                val top = height * 0.84f
                canvas.drawRoundRect(RectF(x, top, x + 58f, height.toFloat()), 8f, 8f, paint)
                x += 120f
            }
        }

        // A faint moving light sweep adds atmosphere without obscuring narration art.
        val lightX = -width.toFloat() * 0.6f + t * width.toFloat() * 2.2f
        paint.shader = LinearGradient(
            lightX, 0f, lightX + width.toFloat() * 0.35f, height.toFloat(),
            0x00FFFFFF, 0x12FFF1D0, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    /**
     * Wind-driven vegetation is drawn as articulated stems, not floating particles.
     * Each blade bends around its rooted base with a slightly different phase and height.
     */
    private fun drawWindDrivenVegetation(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "garden", "farm", "field", "grass", "meadow", "jungle",
            "tree", "village", "park", "जंगल", "बगीचा", "खेत", "घास", "पेड़", "गाँव"
        ).any(prompt::contains)
        if (!nature) return

        val wind = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 0.7).toFloat()
        repeat(34) { i ->
            // Keep the central action readable; vegetation frames the lower side planes.
            val side = if (i % 2 == 0) 1f else -1f
            val column = i / 2
            val x = if (side > 0f) width * (0.025f + column * 0.012f)
                    else width * (0.975f - column * 0.012f)
            val baseY = height * (0.79f + (i % 5) * 0.038f)
            val bladeHeight = height * (0.035f + (i % 4) * 0.009f)
            val phase = i * 0.57f
            val bend = (wind * 7f + gust * 2.2f) * (0.65f + (i % 3) * 0.18f)
            val tipX = x + bend * side
            val tipY = baseY - bladeHeight

            paint.color = if (i % 3 == 0) 0xCC547B43.toInt() else 0xCC3E7040.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f + (i % 3) * 0.65f
            val stem = Path().apply {
                moveTo(x, baseY)
                quadTo(x + bend * side * 0.35f, baseY - bladeHeight * 0.55f,
                    tipX, tipY)
            }
            canvas.drawPath(stem, paint)

            // Small paired leaves follow the same bend, rotating around their attachment.
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xDD6F984E.toInt() else 0xDD477C48.toInt()
            val leafX = x + bend * side * 0.48f
            val leafY = baseY - bladeHeight * 0.56f
            canvas.save()
            canvas.rotate(side * (18f + wind * 10f + phase % 9f), leafX, leafY)
            canvas.drawOval(RectF(leafX - 7f, leafY - 3f, leafX + 5f, leafY + 3f), paint)
            canvas.restore()
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Draws rooted tree trunks with articulated, wind-bent branches and leaf clusters.
     * The trunk remains anchored while branch tips and foliage sway at different phases.
     */
    private fun drawSwayingTreeBranches(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "woodland", "jungle", "grove", "garden", "park", "village",
            "farm", "field", "tree", "trees", "पेड़", "जंगल", "बगीचा", "उद्यान", "गाँव", "खेत"
        ).any(prompt::contains)
        if (!nature) return

        val breeze = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 0.8).toFloat()
        val anchors = listOf(0.055f, 0.19f, 0.81f, 0.945f)
        anchors.forEachIndexed { index, nx ->
            val rootX = width * nx
            val rootY = height * (0.79f + (index % 2) * 0.035f)
            val crownY = height * (0.48f + (index % 2) * 0.045f)
            val direction = if (index < 2) 1f else -1f
            val sway = (breeze * 8f + gust * 2.5f) * (0.72f + index * 0.08f)
            val trunkTopX = rootX + direction * 5f
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = width * 0.012f
            paint.color = 0xFF594536.toInt()
            canvas.drawLine(rootX, rootY, trunkTopX, crownY + height * 0.12f, paint)

            repeat(3) { branch ->
                val startY = crownY + height * (0.12f + branch * 0.055f)
                val startX = trunkTopX + direction * branch * 2f
                val reach = width * (0.075f + branch * 0.012f)
                val branchPhase = breeze * (5.5f + branch * 1.8f) + gust * 1.8f
                val tipX = startX + direction * reach + branchPhase
                val tipY = startY - height * (0.055f + (branch % 2) * 0.018f)
                val branchPath = Path().apply {
                    moveTo(startX, startY)
                    quadTo(startX + direction * reach * 0.48f + branchPhase * 0.35f,
                        startY - height * 0.025f, tipX, tipY)
                }
                paint.strokeWidth = width * (0.0048f - branch * 0.0005f)
                paint.color = 0xFF624B38.toInt()
                canvas.drawPath(branchPath, paint)

                // Foliage clusters are attached to the moving branch tips.
                paint.style = Paint.Style.FILL
                paint.color = if ((index + branch) % 2 == 0) 0xFF315F43.toInt() else 0xFF3E7049.toInt()
                val leafRadius = width * (0.022f + (branch % 2) * 0.004f)
                canvas.save()
                canvas.rotate(direction * (breeze * 7f + branch * 5f), tipX, tipY)
                canvas.drawOval(RectF(tipX - leafRadius, tipY - leafRadius * 0.58f,
                    tipX + leafRadius, tipY + leafRadius * 0.58f), paint)
                canvas.drawOval(RectF(tipX - leafRadius * 0.45f, tipY - leafRadius * 1.05f,
                    tipX + leafRadius * 0.65f, tipY + leafRadius * 0.18f), paint)
                canvas.restore()
                paint.style = Paint.Style.STROKE
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates low shrubs, flexible flower stems, leaves and petals in outdoor scenes.
     * Stems stay rooted while foliage follows a soft, staggered breeze.
     */
    private fun drawSwayingShrubsAndFlowers(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "woodland", "jungle", "grove", "garden", "park", "village",
            "farm", "field", "meadow", "flower", "flowers", "shrub", "bush",
            "पेड़", "जंगल", "बगीचा", "उद्यान", "गाँव", "खेत", "फूल", "झाड़ी", "पौधा"
        ).any(prompt::contains)
        if (!nature) return

        val breeze = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 1.1).toFloat()
        // Side-framing shrubs keep the central narrated action unobstructed.
        repeat(10) { i ->
            val side = if (i % 2 == 0) 1f else -1f
            val column = i / 2
            val x = if (side > 0f) width * (0.035f + column * 0.035f)
                    else width * (0.965f - column * 0.035f)
            val baseY = height * (0.86f + (i % 3) * 0.025f)
            val radius = width * (0.025f + (i % 3) * 0.006f)
            val sway = breeze * (3.5f + (i % 4) * 1.2f) + gust * 1.4f
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xFF356844.toInt() else 0xFF477A48.toInt()
            canvas.drawOval(RectF(x - radius + sway, baseY - radius * 1.25f,
                x + radius + sway, baseY + radius * 0.45f), paint)
            paint.color = 0xFF5A8B50.toInt()
            canvas.drawOval(RectF(x - radius * 0.7f - sway * 0.35f, baseY - radius * 0.85f,
                x + radius * 0.35f - sway * 0.35f, baseY + radius * 0.1f), paint)
        }

        val flowerTerms = listOf("flower", "flowers", "blossom", "rose", "tulip", "sunflower",
            "फूल", "गुलाब", "कमल", "खिल")
        if (flowerTerms.none(prompt::contains)) {
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 1f
            return
        }

        repeat(7) { i ->
            val x = width * (0.12f + i * 0.125f)
            val baseY = height * (0.88f - (i % 3) * 0.018f)
            val stemHeight = height * (0.075f + (i % 3) * 0.012f)
            val phase = i * 0.91f
            val sway = breeze * (4f + (i % 3) * 1.8f) + gust * 1.3f
            val tipX = x + sway
            val tipY = baseY - stemHeight

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f
            paint.color = 0xFF3E7847.toInt()
            val stem = Path().apply {
                moveTo(x, baseY)
                quadTo(x + sway * 0.35f, baseY - stemHeight * 0.55f, tipX, tipY)
            }
            canvas.drawPath(stem, paint)

            paint.style = Paint.Style.FILL
            paint.color = 0xFF4D8B4B.toInt()
            canvas.save()
            canvas.rotate(sway * 1.8f, x + sway * 0.35f, baseY - stemHeight * 0.55f)
            canvas.drawOval(RectF(x - 10f, baseY - stemHeight * 0.63f,
                x + 1f, baseY - stemHeight * 0.43f), paint)
            canvas.drawOval(RectF(x + 1f, baseY - stemHeight * 0.78f,
                x + 12f, baseY - stemHeight * 0.58f), paint)
            canvas.restore()

            // Petals rotate gently around the moving flower head, not around the screen.
            canvas.save()
            canvas.rotate(sway * 1.35f + kotlin.math.sin(t * Math.PI * 2.0 + phase).toFloat() * 3f,
                tipX, tipY)
            paint.color = when (i % 4) {
                0 -> 0xFFFFC5D2.toInt()
                1 -> 0xFFFFD66E.toInt()
                2 -> 0xFFE9C4FF.toInt()
                else -> 0xFFFFE8B0.toInt()
            }
            repeat(5) { petal ->
                val angle = petal * 72f
                canvas.save()
                canvas.rotate(angle, tipX, tipY)
                canvas.drawOval(RectF(tipX - 3.5f, tipY - 11f, tipX + 3.5f, tipY - 2f), paint)
                canvas.restore()
            }
            paint.color = 0xFFFFD34E.toInt()
            canvas.drawCircle(tipX, tipY, 3.2f, paint)
            canvas.restore()
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates weather as scene elements: drifting cloud masses, falling rain and
     * brief storm lightning. Lightning is gated by storm/thunder/electricity wording.
     */
    private fun drawAnimatedStormAtmosphere(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val rainScene = listOf("rain", "rainy", "rainfall", "बारिश", "वर्षा", "बरसात").any(prompt::contains)
        val cloudScene = rainScene || listOf("cloud", "cloudy", "overcast", "storm", "thunder",
            "बादल", "मेघ", "तूफान", "आंधी").any(prompt::contains)
        if (!cloudScene) return

        val storm = listOf("storm", "thunder", "lightning", "thunderstorm", "तूफान", "बिजली", "गर्जना").any(prompt::contains)
        val cloudBaseY = height * 0.105f
        // Three overlapping cloud banks drift at different speeds to create depth.
        repeat(3) { bank ->
            val speed = 13f + bank * 9f
            val span = width * 0.48f
            val drift = (t * speed * (if (bank == 1) -1f else 1f) + bank * width * 0.39f) % (width + span)
            val cx = drift - span * 0.5f
            val cy = cloudBaseY + bank * height * 0.045f
            val cloudWidth = width * (0.34f + bank * 0.045f)
            val cloudHeight = height * (0.045f + bank * 0.008f)
            paint.style = Paint.Style.FILL
            paint.color = when {
                storm -> if (bank == 0) 0xB94C5664.toInt() else 0x995B6674.toInt()
                else -> if (bank == 0) 0xBFEAF0F4.toInt() else 0x99FFFFFF.toInt()
            }
            canvas.drawOval(RectF(cx, cy, cx + cloudWidth, cy + cloudHeight), paint)
            canvas.drawCircle(cx + cloudWidth * 0.27f, cy + cloudHeight * 0.18f, cloudHeight * 0.55f, paint)
            canvas.drawCircle(cx + cloudWidth * 0.52f, cy - cloudHeight * 0.08f, cloudHeight * 0.72f, paint)
            canvas.drawCircle(cx + cloudWidth * 0.76f, cy + cloudHeight * 0.16f, cloudHeight * 0.52f, paint)
        }

        if (rainScene) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f
            repeat(115) { i ->
                val speed = 390f + (i % 7) * 54f
                val x = (i * 83f + t * (125f + (i % 5) * 19f)) % (width + 90f) - 45f
                val y = (i * 137f + t * speed) % (height * 0.88f)
                paint.color = if (i % 3 == 0) 0x887CCBE8.toInt() else 0x667DB5D2
                canvas.drawLine(x, y, x - 8f, y + 24f + (i % 4) * 4f, paint)
            }
        }

        if (storm) {
            // A short, irregular flash; the bolt is visible only during the flash window.
            val cycle = (t * 2.7f) % 1f
            val flash = (cycle < 0.075f || (cycle in 0.12f..0.155f))
            if (flash) {
                val alpha = if (cycle < 0.075f) 42 else 22
                paint.style = Paint.Style.FILL
                paint.color = (alpha shl 24) or 0x00DCEBFF
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                val boltX = width * (0.28f + ((t * 1.7f).toInt() % 3) * 0.22f)
                val bolt = Path().apply {
                    moveTo(boltX, height * 0.12f)
                    lineTo(boltX - width * 0.025f, height * 0.20f)
                    lineTo(boltX + width * 0.012f, height * 0.20f)
                    lineTo(boltX - width * 0.035f, height * 0.31f)
                }
                paint.color = 0xDDF7FCFF.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width * 0.009f
                paint.strokeJoin = Paint.Join.ROUND
                canvas.drawPath(bolt, paint)
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates fire, rising smoke and drifting embers only in scenes that mention them.
     */
    private fun drawAnimatedFireAtmosphere(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val fireScene = listOf("fire", "flame", "burning", "bonfire", "campfire", "आग", "अग्नि", "लपट", "जलता").any(prompt::contains)
        val smokeScene = listOf("smoke", "smoky", "धुआँ", "धुंआ", "धुएँ").any(prompt::contains)
        if (!fireScene && !smokeScene) return

        val fireX = width * 0.5f
        val groundY = height * 0.79f
        if (fireScene) {
            // Layered tongues of flame stretch upward and change width/height independently.
            repeat(9) { i ->
                val phase = t * (Math.PI * 2.0 * (1.05 + (i % 4) * 0.13)) + i * 1.71
                val sway = kotlin.math.sin(phase).toFloat() * (width * 0.012f)
                val flicker = 0.78f + 0.22f * kotlin.math.sin(phase * 1.7).toFloat()
                val x = fireX + (i - 4) * width * 0.018f + sway
                val flameHeight = height * (0.075f + (i % 4) * 0.022f) * flicker
                val flameWidth = width * (0.018f + (i % 3) * 0.004f) * flicker
                val flame = Path().apply {
                    moveTo(x - flameWidth, groundY)
                    quadTo(x - flameWidth * 0.78f + sway, groundY - flameHeight * 0.55f,
                        x + sway * 0.25f, groundY - flameHeight)
                    quadTo(x + flameWidth * 1.1f + sway, groundY - flameHeight * 0.48f,
                        x + flameWidth, groundY)
                    close()
                }
                paint.style = Paint.Style.FILL
                paint.color = when (i % 3) {
                    0 -> 0xFFFF4B16.toInt()
                    1 -> 0xFFFF8A24.toInt()
                    else -> 0xFFFFC247.toInt()
                }
                canvas.drawPath(flame, paint)
            }
            // Bright inner flame gives the fire depth rather than a flat orange shape.
            val innerFlicker = 0.9f + 0.1f * kotlin.math.sin(t * Math.PI * 8.0).toFloat()
            paint.color = 0xFFFFE27A.toInt()
            canvas.drawOval(RectF(fireX - width * 0.035f, groundY - height * 0.095f * innerFlicker,
                fireX + width * 0.035f, groundY), paint)

            // Embers rise with individual drift, speed and brief brightness pulses.
            repeat(32) { i ->
                val phase = (t * (0.32f + (i % 6) * 0.055f) + i * 0.137f) % 1f
                val x = fireX + kotlin.math.sin(t * 5.1f + i * 1.9f) * (width * (0.025f + (i % 5) * 0.009f)) +
                    (i % 7 - 3).toFloat() * width * 0.012f
                val y = groundY - phase * height * (0.20f + (i % 5) * 0.045f)
                val pulse = 0.55f + 0.45f * kotlin.math.sin(t * 12f + i).toFloat().let { abs(it) }
                paint.color = ((pulse * 210f).toInt().coerceIn(0, 255) shl 24) or 0x00FFB34A
                canvas.drawCircle(x, y, 1.5f + (i % 3), paint)
            }
        }

        if (smokeScene || fireScene) {
            // Soft smoke puffs spiral upward and widen as they rise.
            repeat(if (smokeScene) 14 else 8) { i ->
                val rise = (t * (0.16f + (i % 4) * 0.025f) + i * 0.071f) % 1f
                val drift = kotlin.math.sin(t * 2.4f + i * 0.8f) * width * 0.035f
                val x = fireX + drift + (i % 5 - 2) * width * 0.012f
                val y = groundY - height * (0.10f + rise * 0.47f)
                val radius = width * (0.018f + rise * 0.045f)
                val alpha = (38f * (1f - rise * 0.48f)).toInt().coerceIn(12, 42)
                paint.color = (alpha shl 24) or 0x005C626B
                canvas.drawCircle(x, y, radius, paint)
                canvas.drawCircle(x - radius * 0.55f, y + radius * 0.12f, radius * 0.66f, paint)
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Adds layered, continuously moving wave crests and ripples to water scenes.
     * The lower-water clip keeps the motion away from the character and key story action.
     */
    private fun drawAnimatedWaterSurface(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val water = listOf(
            "river", "lake", "sea", "ocean", "water", "stream", "pond", "beach",
            "नदी", "झील", "समुद्र", "पानी", "तालाब", "नाला", "समुद्र तट"
        ).any(prompt::contains)
        if (!water) return

        val save = canvas.save()
        val waterTop = height * 0.61f
        canvas.clipRect(0f, waterTop, width.toFloat(), height.toFloat())
        val phase = t * (Math.PI * 2.0).toFloat()

        // Broad, low-contrast wave bands travel sideways at different speeds.
        repeat(5) { band ->
            val centerY = waterTop + height * (0.055f + band * 0.073f)
            val amplitude = 5f + band * 1.7f
            val offset = (t * (42f + band * 13f)) % (width * 0.42f)
            val wave = Path().apply {
                moveTo(-width * 0.1f, centerY)
                var x = -width * 0.1f
                while (x <= width * 1.1f) {
                    val local = x + offset
                    val y = centerY +
                        kotlin.math.sin(local / (width * 0.105f) + phase * (0.72f + band * 0.08f)) * amplitude +
                        kotlin.math.sin(local / (width * 0.047f) - phase * 0.43f) * 2.2f
                    lineTo(x, y)
                    x += 18f
                }
            }
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.5f + band * 0.45f
            paint.color = if (band % 2 == 0) 0x557FE4E8 else 0x4465C5D6
            canvas.drawPath(wave, paint)
        }

        // Short highlights slide and rise/fall subtly, giving each ripple its own motion.
        paint.style = Paint.Style.FILL
        repeat(  36 ) { i ->
            val lane = i % 11
            val x = (i * 73f + t * (58f + lane * 7f)) % (width + 100f) - 50f
            val baseY = waterTop + height * (0.035f + lane * 0.078f)
            val y = baseY + kotlin.math.sin(phase + i * 0.83f) * (2.5f + lane % 3)
            val length = 18f + (i % 5) * 8f
            paint.color = if (i % 3 == 0) 0x99E5FFFF.toInt() else 0x668CE0E9.toInt()
            canvas.drawRoundRect(RectF(x, y, x + length, y + 2.4f + (i % 2)), 2f, 2f, paint)
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
        canvas.restoreToCount(save)
    }

    /**
     * Creates a low-memory sequence of illustrated frames from the spoken narration.
     * The scene meaning is inferred from the narration, then motion is layered over
     * one reusable background. Frames are written one at a time (never retained in RAM).
     */
    /** Rebuilds the scene environment from moving vector layers on every frame. */
    private fun drawAnimatedSceneWorld(
        canvas: Canvas, width: Int, height: Int, t: Float,
        environment: PreparedEnvironmentBlueprint, paint: Paint
    ) {
        val seed = environment.seed
        val night = environment.isNight
        val indoor = environment.environmentType == "indoor"
        val city = environment.environmentType == "city"
        val water = environment.environmentType == "water"
        val nature = environment.environmentType == "nature"
        val top = if (indoor) 0xFF35434D.toInt() else if (night) 0xFF111B39.toInt() else 0xFF69AFCB.toInt()
        val bottom = if (indoor) 0xFF8A7667.toInt() else if (night) 0xFF293A50.toInt() else 0xFFB9D9CE.toInt()
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        if (indoor) {
            paint.color = 0xFF5C514A.toInt()
            canvas.drawRect(0f, height * 0.70f, width.toFloat(), height.toFloat(), paint)
            paint.color = 0xFFB79B78.toInt()
            canvas.drawRect(0f, height * 0.685f, width.toFloat(), height * 0.705f, paint)
            val beamX = ((t * 1.35f + (seed and 255) / 255f) % 1.4f - 0.2f) * width
            paint.shader = LinearGradient(beamX, 0f, beamX + width * 0.32f, height * 0.72f, 0x00FFF0C0, 0x22FFF0C0, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.72f, paint)
            paint.shader = null
        } else {
            if (!night) repeat(5) { n ->
                val x = ((n * width * 0.27f + t * width * (0.42f + n * 0.10f)) % (width + 240f)) - 120f
                val y = height * (0.10f + (n % 3) * 0.085f)
                paint.color = 0x55FFFFFF
                canvas.drawOval(RectF(x, y, x + width * 0.20f, y + height * 0.035f), paint)
                canvas.drawOval(RectF(x + width * 0.045f, y - height * 0.025f, x + width * 0.14f, y + height * 0.055f), paint)
            }
            if (night) repeat(40) { n ->
                val x = (n * 83f) % width
                val y = (n * 137f) % (height * 0.58f).toInt().coerceAtLeast(1)
                val alpha = (100 + 100 * (0.5f + 0.5f * kotlin.math.sin(t * 6.28f + n))).toInt()
                paint.color = (alpha shl 24) or 0x00FFFFFF
                canvas.drawCircle(x, y, 1.5f + n % 3, paint)
            }
            val horizon = height * 0.69f
            val drift = kotlin.math.sin(t * 6.28f).toFloat() * width * 0.012f
            paint.color = if (nature) 0xFF426F55.toInt() else if (city) 0xFF647783.toInt() else 0xFF6F9A88.toInt()
            val hills = Path().apply {
                moveTo(0f, horizon); lineTo(width * 0.18f + drift, height * 0.48f)
                lineTo(width * 0.42f - drift, height * 0.60f); lineTo(width * 0.68f + drift, height * 0.45f)
                lineTo(width.toFloat(), height * 0.62f); lineTo(width.toFloat(), height.toFloat()); lineTo(0f, height.toFloat()); close()
            }
            canvas.drawPath(hills, paint)
            if (city) repeat(7) { n ->
                val bw = width * (0.07f + (n % 3) * 0.025f)
                val x = n * width * 0.16f - (t * width * 0.025f % (width * 0.16f))
                val bh = height * (0.12f + (n % 4) * 0.045f)
                paint.color = 0xFF52636F.toInt()
                canvas.drawRect(x, horizon - bh, x + bw, horizon, paint)
                paint.color = if (night) 0xFFFFD88A.toInt() else 0x88D8E8D8.toInt()
                repeat(3) { row ->
                    val wy = horizon - bh + row * height * 0.035f
                    canvas.drawRect(x + bw * 0.22f, wy, x + bw * 0.34f, wy + height * 0.018f, paint)
                }
            }
            paint.color = if (water) 0xFF287F98.toInt() else if (nature) 0xFF315D45.toInt() else 0xFF526D61.toInt()
            canvas.drawRect(0f, height * 0.78f, width.toFloat(), height.toFloat(), paint)
            if (water) repeat(30) { n ->
                val x = (n * 61f + t * width * (0.16f + (n % 5) * 0.018f)) % (width + 90f) - 45f
                val y = height * (0.80f + (n % 12) * 0.017f)
                paint.color = 0x99C7F2F0.toInt()
                canvas.drawRoundRect(RectF(x, y, x + width * (0.045f + (n % 3) * 0.012f), y + 3f), 3f, 3f, paint)
            } else repeat(24) { n ->
                val x = (n * 53f - t * width * (0.10f + (n % 4) * 0.025f)) % (width + 60f)
                val y = height * (0.82f + (n % 8) * 0.022f)
                paint.color = 0x557FE0A0
                canvas.drawLine(x, y, x + width * 0.035f, y - 2f, paint)
            }
        }
    }

    /**
     * Remap scene time through the precompiled beat boundaries. Each interval
     * becomes one deliberate acting phase, while the background keeps real time.
     */
    private fun motionProgressAt(progress: Float, beats: List<AnimationMotionBeat>): Float {
        if (beats.size < 2) return progress.coerceIn(0f, 1f)
        val p = progress.coerceIn(0f, 1f)
        val segment = (0 until beats.lastIndex).firstOrNull { index ->
            p <= beats[index + 1].progress
        } ?: beats.lastIndex - 1
        val start = beats[segment].progress.coerceIn(0f, 1f)
        val end = beats[segment + 1].progress.coerceIn(start + 0.001f, 1f)
        val local = ((p - start) / (end - start)).coerceIn(0f, 1f)
        val eased = local * local * (3f - 2f * local)
        return ((segment + eased) / beats.lastIndex).coerceIn(0f, 1f)
    }

    fun renderAnimatedFrames(
        scene: Scene, outputDir: File, durationMs: Long, fps: Int = 8,
        style: IllustrationStyle = IllustrationStyle.FLAT_VECTOR,
        logoFile: File? = null, targetWidth: Int = 720, targetHeight: Int = 1280,
        preparedActionId: Int? = null,
        preparedMotionBeats: List<AnimationMotionBeat> = emptyList(),
        preparedPropIds: List<String> = emptyList(),
        preparedPropAssets: List<PreparedPropAsset> = emptyList(),
        preparedCharacterMotionFrames: List<PreparedCharacterMotionFrame> = emptyList(),
        preparedCharacterJointFrames: List<PreparedCharacterJointFrame> = emptyList(),
        preparedInteractionFrames: List<PreparedInteractionFrame> = emptyList(),
        preparedEnvironment: PreparedEnvironmentBlueprint? = null,
        preparedCharacterDesign: PreparedCharacterDesign? = null
    ): List<Pair<File, Long>> {
        require(preparedEnvironment != null) { "Prepared scene environment is missing. Prepare and save the environment before rendering." }
        require(preparedCharacterDesign != null) { "Prepared character design is missing. Prepare and save the character before rendering." }
        outputDir.mkdirs()
        // Export uses animated vector layers only; no still scene image is created or decoded.
        val base = Bitmap.createBitmap(targetWidth.coerceAtLeast(180), targetHeight.coerceAtLeast(320), Bitmap.Config.ARGB_8888)
        val safeFps = fps.coerceIn(25, 30)
        val frameCount = ((durationMs.coerceAtLeast(1L) * safeFps) / 1000L).toInt().coerceIn(1, 3_600)
        val frameDuration = durationMs / frameCount
        val remainder = durationMs % frameCount
        // The storyboard visual prompt can describe an action that the spoken line does not repeat.
        // Use both sources so the character animation follows the actual scene direction.
        val narration = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ") + " " + scene.subjectDescription).lowercase()
        // Select the character's acting independently from environmental animation.
        // Match meaningful action phrases rather than short fragments: e.g. "रो" also
        // occurs in "रोशनी", and "भाग" occurs in "भाग्य", which caused false poses.
        val detectedAction = when {
            listOf("बैठ", "बैठा", "बैठकर", "sit", "sitting", "seated").any(narration::contains) -> 3
            listOf("दौड़", "दौड़ता", "दौड़ती", "भाग रहा", "भाग रही", "भागकर", "तेज़ी से दौड़", "run", "running", "sprint").any(narration::contains) -> 2
            listOf("सोच", "विचार", "चिंतन", "think", "thinking", "wonder").any(narration::contains) -> 4
            listOf("रो रहा", "रो रही", "रोने लगा", "रोने लगी", "रो पड़ा", "रो पड़ी", "आँसू", "आंसू", "दुख", "उदास", "cry", "crying", "sad").any(narration::contains) -> 5
            listOf("हँस", "हंस", "मुस्क", "खुश", "laugh", "laughing", "smile", "happy").any(narration::contains) -> 6
            listOf("नमस्ते", "सलाम", "स्वागत", "अभिवादन", "हाथ हिल", "greet", "wave", "hello").any(narration::contains) -> 7
            listOf("काम कर", "काम करते", "काम करती", "मेहनत", "लिख", "बनाता", "बनाती", "work", "working", "write", "writing").any(narration::contains) -> 8
            listOf("इशारा", "दिखा", "बताया", "उंगली", "point", "pointing", "indicate").any(narration::contains) -> 9
            listOf("जश्न", "जीत गया", "जीत गई", "तालियाँ", "ताली", "उछल", "celebrate", "celebration", "cheer", "victory").any(narration::contains) -> 10
            listOf("समझा", "समझाया", "बता रहा", "बता रही", "समझाते", "व्याख्या", "explain", "explaining", "present").any(narration::contains) -> 11
            listOf("नाच", "नृत्य", "थिरक", "dance", "dancing").any(narration::contains) -> 12
            listOf("पढ़ रहा", "पढ़ रही", "किताब पढ़", "पढ़ाई", "reading", "read a book", "studying").any(narration::contains) -> 13
            listOf("फोन पर", "मोबाइल", "कॉल कर", "बात कर रहा", "बात कर रही", "phone", "calling", "talking on").any(narration::contains) -> 14
            listOf("खाना बना", "खाना पक", "रसोई", "पका रहा", "पका रही", "चॉप", "काट रहा", "गूंथ", "तल", "परोस", "cooking", "cook", "stirring", "kneading", "baking", "frying", "chopping vegetables", "serving food").any(narration::contains) -> 15
            listOf("पौधे लगा", "पानी दे रहा", "पानी दे रही", "बागवानी", "बीज बो", "खरपतवार", "मिट्टी खोद", "gardening", "watering plants", "planting", "pruning", "harvesting", "weeding", "raking leaves", "potting plants").any(narration::contains) -> 16
            listOf("गेंद खेल", "फुटबॉल", "क्रिकेट", "kick", "kicking", "playing ball", "throwing", "bouncing a ball", "dribbling", "shooting a ball", "hitting a ball", "batting").any(narration::contains) -> 17
            listOf("सो रहा", "सो रही", "आराम कर रहा", "आराम कर रही", "sleeping", "lying down", "resting").any(narration::contains) -> 18
            listOf("पेंटिंग", "चित्र बना", "रंग भर", "ब्रश चला", "कैनवास", "painting", "paintbrush", "drawing a picture", "sketching", "coloring", "illustrating", "painting a wall").any(narration::contains) -> 19
            listOf("सफाई कर", "झाड़ू", "पोछा", "पोंछ रहा", "बर्तन धो", "कपड़े धो", "cleaning", "sweeping", "mopping", "dusting", "scrubbing", "wiping", "washing dishes", "vacuuming", "polishing").any(narration::contains) -> 20
            listOf("व्यायाम", "कसरत", "पुशअप", "दंड बैठक", "वजन उठा", "दौड़ लगा", "exercise", "workout", "push-up", "lifting weights", "squatting", "stretching", "doing yoga", "cycling on a bike").any(narration::contains) -> 21
            listOf("गिटार", "वाद्य", "संगीत बजा", "गाना गा", "तबला", "ढोल", "बांसुरी", "playing guitar", "playing music", "singing", "drumming", "playing piano", "strumming", "playing violin", "playing flute").any(narration::contains) -> 22
            listOf("फोटो खींच", "तस्वीर ले", "कैमरा", "selfie", "taking a photo", "photographing", "camera", "filming", "recording a video").any(narration::contains) -> 23
            listOf("खरीदारी", "सामान खरीद", "बाजार से", "shopping", "buying groceries", "picking items", "placing items in a basket", "paying at a counter").any(narration::contains) -> 24
            listOf("खाना खा", "पी रहा", "पी रही", "चाय पी", "पानी पी", "निवाला", "कौर", "eating", "drinking", "having tea", "taking a bite", "chewing", "serving a meal").any(narration::contains) -> 25
            listOf("बॉक्स उठा", "सामान उठा", "डिब्बा उठा", "उठाकर ले", "ढो रहा", "carrying a box", "lifting a box", "carrying luggage", "lifting a heavy object", "moving furniture", "carrying a bag").any(narration::contains) -> 26
            listOf("चल रहा", "चल रही", "चलते हुए", "चलकर", "चल पड़ा", "चल पड़ी", "यात्रा", "सफर", "आगे बढ़", "walk", "walking", "journey", "travel").any(narration::contains) -> 1
            listOf("jump", "jumping", "leap", "कूद", "छलांग") .any(narration::contains) -> 27
            listOf("climb", "climbing", "ladder", "चढ़") .any(narration::contains) -> 28
            listOf("crawl", "crawling", "रेंग") .any(narration::contains) -> 29
            listOf("cycling", "cycle", "pedal", "साइकिल") .any(narration::contains) -> 30
            listOf("swim", "swimming", "तैर") .any(narration::contains) -> 31
            listOf("drive", "driving", "steer", "गाड़ी चला") .any(narration::contains) -> 32
            listOf("push", "pushing", "धक्का") .any(narration::contains) -> 33
            listOf("pull", "pulling", "खींच") .any(narration::contains) -> 34
            listOf("throw", "throwing", "फेंक") .any(narration::contains) -> 35
            listOf("catch", "catching", "पकड़") .any(narration::contains) -> 36
            listOf("kick", "kicking", "लात") .any(narration::contains) -> 37
            listOf("bow", "bowing", "झुक") .any(narration::contains) -> 38
            listOf("pray", "praying", "प्रार्थना", "दुआ") .any(narration::contains) -> 39
            listOf("hug", "hugging", "गले लग") .any(narration::contains) -> 40
            listOf("handshake", "shaking hands", "हाथ मिल") .any(narration::contains) -> 41
            listOf("open door", "opening door", "दरवाज़ा खोल") .any(narration::contains) -> 42
            listOf("carrying a child", "holding baby", "बच्चे को गोद") .any(narration::contains) -> 43
            listOf("stretch", "stretching", "अंगड़ाई") .any(narration::contains) -> 44
            listOf("yoga", "योगासन", "योग") .any(narration::contains) -> 45
            listOf("washing", "कपड़े धो") .any(narration::contains) -> 46
            listOf("ironing", "इस्त्री") .any(narration::contains) -> 47
            listOf("typing", "टाइप", "कीबोर्ड पर", "कंप्यूटर पर लिख") .any(narration::contains) -> 48
            listOf("chopping", "सब्जी काट", "काट रहा है", "काट रही है", "slicing", "cutting vegetables") .any(narration::contains) -> 49
            listOf("hammering", "कील ठोक", "हथौड़ा मार", "ठोक रहा", "ठोक रही") .any(narration::contains) -> 50
            listOf("sawing", "लकड़ी काट", "आरी चला", "sawing wood") .any(narration::contains) -> 51
            listOf("digging", "खुदाई", "खोद", "फावड़ा चला") .any(narration::contains) -> 52
            listOf("skating", "स्केटिंग") .any(narration::contains) -> 53
            listOf("rowing", "चप्पू चल") .any(narration::contains) -> 54
            listOf("horse riding", "घुड़सवारी") .any(narration::contains) -> 55
            listOf("skipping rope", "रस्सी कूद") .any(narration::contains) -> 56
            listOf("saluting", "सलाम") .any(narration::contains) -> 57
            listOf("sneaking", "दबे पांव") .any(narration::contains) -> 58
            listOf("marching", "कदमताल") .any(narration::contains) -> 59
            listOf("kneeling", "घुटने टेक") .any(narration::contains) -> 60
            listOf("climbing a ladder", "सीढ़ी पर चढ़") .any(narration::contains) -> 61
            listOf("long jump", "hurdle", "दौड़कर कूद") .any(narration::contains) -> 62
            listOf("partner dance", "dancing together", "साथ नाच") .any(narration::contains) -> 63
            listOf("delivery", "डिलीवरी") .any(narration::contains) -> 64
            listOf("sweeping floor", "झाड़ू लगा") .any(narration::contains) -> 65
            listOf("planting seeds", "बीज बो") .any(narration::contains) -> 66
            listOf("fishing", "मछली पकड़") .any(narration::contains) -> 67
            // Unknown but clearly physical verbs should still animate an active
            // interaction instead of leaving the subject in an idle pose.
            else -> if (listOf(
                "repair", "assemble", "build", "fix", "fold", "pack", "unpack",
                "open", "close", "carry", "lift", "place", "move", "push", "pull",
                "plant", "water", "wash", "wipe", "scrub", "stir", "mix", "serve",
                "climb", "throw", "catch", "hold", "grip", "turn", "press",
                "मरम्मत", "जोड़", "बनाया", "बनाने", "मोड़", "पैक", "खोल", "बंद",
                "उठा", "रख", "हटाया", "धकेल", "खींच", "धो", "मिला", "घुमाया",
                "पकड़ा", "थामा", "दबाया", "लगाया", "सजाया"
            ).any(narration::contains)) 8 else 0
        }
        // A prepared blueprint is authoritative, including actionId 0 (an
        // explicitly prepared neutral/unknown action). Never re-classify a scene
        // during rendering: doing so silently reintroduced the legacy action
        // catalogs and could make the rendered action differ from "Animation Ready".
        // The detector remains only for legacy callers that have no saved plan.
        val action = preparedActionId ?: detectedAction
        val frames = ArrayList<Pair<File, Long>>(frameCount)
        // Load the prebuilt transparent object frames once per scene, not once per
        // video frame. Legacy blueprints without sprite paths retain procedural fallback.
        val preparedSpriteFrames = linkedMapOf<String, List<Bitmap>>()
        try {
            preparedPropAssets.filter { it.frameFiles.isNotEmpty() }.forEach { asset ->
                val decoded = asset.frameFiles.map { path ->
                    BitmapFactory.decodeFile(path)
                        ?: throw IllegalStateException("Prepared prop frame is missing or unreadable: $path")
                }
                preparedSpriteFrames[asset.assetId] = decoded
            }
            repeat(frameCount) { index ->
                val t = index.toFloat() / frameCount.coerceAtLeast(1)
                val actionT = motionProgressAt(t, preparedMotionBeats)
                val frame = android.graphics.Bitmap.createBitmap(base.width, base.height, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frame)
                // A deterministic cinematic camera move per scene: gentle push/pull,
                // lateral tracking and vertical drift. Easing avoids abrupt starts/stops.
                val eased = t * t * (3f - 2f * t)
                // Eight cinematic camera grammars with restrained movement for mobile rendering.
                // Camera grammar follows scene content, not its small sequential ID
                // (IDs 1–8 repeated across every story previously produced the same shots).
                val cameraSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
                val cameraShot = Math.floorMod(cameraSeed, 8)
                val wave = kotlin.math.sin(t * Math.PI).toFloat()
                val cycle = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
                val zoom = when (cameraShot) {
                    0 -> 1.018f + 0.060f * eased
                    1 -> 1.078f - 0.060f * eased
                    2 -> 1.045f + 0.020f * wave
                    3 -> 1.055f + 0.012f * cycle
                    4 -> 1.025f + 0.052f * eased
                    5 -> 1.065f - 0.035f * eased
                    6 -> 1.040f + 0.025f * wave
                    else -> 1.030f + 0.045f * eased
                }
                val sw = base.width * zoom
                val sh = base.height * zoom
                val travel = kotlin.math.sin(t * Math.PI).toFloat()
                val panX = when (cameraShot) {
                    2, 6 -> -base.width * 0.025f * travel
                    3 -> base.width * 0.009f * cycle
                    4 -> base.width * 0.018f * travel
                    5 -> base.width * 0.022f * travel
                    else -> base.width * 0.012f * cycle
                }
                val panY = when (cameraShot) {
                    1, 4 -> -base.height * 0.012f * travel
                    5 -> base.height * 0.014f * travel
                    3 -> base.height * 0.006f * cycle
                    else -> 0f
                }
                val dst = RectF(
                    (base.width - sw) / 2f + panX,
                    (base.height - sh) / 2f + panY,
                    (base.width + sw) / 2f + panX,
                    (base.height + sh) / 2f + panY
                )
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                drawAnimatedSceneWorld(canvas, base.width, base.height, t, preparedEnvironment, p)
                // Prop discovery must receive the complete storyboard beat. The old prompt
                // omitted narration, actionDescription and objectDescriptions, so objects
                // mentioned only in the story (such as a cycle or box) never reached the prop renderer.
                val prompt = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " +
                    scene.objectDescriptions.joinToString(" ") + " " + scene.subjectDescription + " " +
                    scene.environmentDescription).lowercase()
                val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior").any(prompt::contains)
                // Apply the same camera transform to foreground actors and props as the
                // background. Previously only the background used this transform, making
                // the world appear to slide while the character stayed pinned to the screen.
                canvas.save()
                canvas.translate((base.width - sw) / 2f + panX, (base.height - sh) / 2f + panY)
                canvas.scale(zoom, zoom)
                drawSceneProps(canvas, p, prompt, base.width, base.height, indoor, scene.id, t, preparedPropIds, preparedPropAssets, preparedSpriteFrames)
                canvas.save(); canvas.scale(base.width / 720f, base.height / 1280f)
                drawNarratedInteractionObject(canvas, p, scene, action, actionT, preparedInteractionFrames)
                canvas.restore()
                canvas.save()
                canvas.scale(base.width / 720f, base.height / 1280f)
                drawAnimatedSubject(canvas, scene, actionT, action, p, style, preparedCharacterMotionFrames, preparedCharacterJointFrames, preparedCharacterDesign)
                canvas.restore()
                canvas.restore()
                // A separate near-camera plane creates foreground occlusion/parallax
                // after the actor and props, without covering the central action.
                val file = File(outputDir, "frame_${scene.id}_${index.toString().padStart(4, '0')}.jpg")
                FileOutputStream(file).use { check(frame.compress(Bitmap.CompressFormat.JPEG, 86, it)) { "Could not write animated scene frame." } }
                frame.recycle()
                if (logoFile != null && logoFile.exists()) SceneImageLabeler.applyLogo(file, logoFile)
                frames += file to (frameDuration + if (index == frameCount - 1) remainder else 0L)
            }
        } finally {
            preparedSpriteFrames.values.flatten().forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            base.recycle()
        }
        return frames
    }

}