package com.myspace.app.data.remote

import com.myspace.app.domain.Scene
import com.myspace.app.media.SafeInlineSvgValidator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay


/**
 * Reject incomplete or multi-primitive character rigs before they can be
 * downgraded to neutral preview placeholders by the importer.
 */
internal fun geminiCharacterLayerError(sceneId: String, layers: JSONArray): String? {
    val required = setOf(
        "HEAD", "CHEST", "LEFT_WRIST", "LEFT_HAND",
        "RIGHT_WRIST", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT"
    )
    val names = mutableListOf<String>()
    for (index in 0 until layers.length()) {
        val layer = layers.optJSONObject(index)
            ?: return "Scene $sceneId character layer $index is not a JSON object."
        val name = layer.optString("layerName").trim().uppercase()
        if (name.isBlank()) return "Scene $sceneId character layer $index has no layerName."
        if (name in names) return "Scene $sceneId has duplicate character layer '$name'."
        names += name
        val svg = layer.optString("svg")
        if (!SafeInlineSvgValidator.isStickFigureLayer(svg, name)) {
            val expectedGeometry = when {
                name == "HEAD" -> "must contain exactly one circle or ellipse and no extra drawable geometry"
                name.endsWith("_HAND") -> "must contain exactly one tiny hand primitive or one short stroked line"
                else -> "must contain exactly one visible stroked line or one simple M/L path, with no extra drawable geometry"
            }
            return "Scene $sceneId character layer '$name' $expectedGeometry."
        }
    }
    val missing = required - names.toSet()
    return if (missing.isEmpty()) null
    else "Scene $sceneId is missing required stick-figure layers: ${missing.sorted().joinToString()}."
}

/** Returns true when the model service is saturated, quota-limited, or unavailable. */
internal fun isGeminiCapacityOrQuotaFailure(message: String): Boolean {
    val value = message.lowercase()
    return listOf(
        "high demand", "temporarily busy", "overloaded", "service unavailable",
        "quota/rate limit", "quota exceeded", "rate limit", "too many requests",
        "resource exhausted", "timed out", "timeout", "internet connection", "no internet", "unknownhost", "connection refused", "429", "503"
    ).any { value.contains(it) }
}

/**
 * Keeps the four authored inputs distinct: visual scene metadata + scene description
 * define composition, while action metadata + verbatim narration define movement.
 */
internal fun sceneDesignInput(scenes: List<Scene>): JSONArray = JSONArray().apply {
    scenes.forEach { scene ->
        put(JSONObject().apply {
            put("sceneId", scene.id.toString())
            put("durationMs", scene.durationSec * 1000L)
            put("scene", scene.visualPrompt)
            put("visualSceneMetadata", JSONObject().apply {
                put("subject", scene.subjectDescription)
                put("objects", JSONArray(scene.objectDescriptions))
                put("environment", scene.environmentDescription)
            })
            put("actionMetadata", scene.actionDescription)
            put("narration", scene.narration)
        })
    }
}

/**
 * Requests a story-specific, editable 2D vector scene package from Gemini.
 * The response is data only: it is validated here and must be converted to a
 * StoryAnimationPlan and persisted before any renderer is allowed to run.
 */
@Singleton
class Gemini2DVisualDesigner @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(240, TimeUnit.SECONDS)
        .build()

    suspend fun design(
        apiKey: String,
        scenes: List<Scene>,
        compactOutput: Boolean = false,
        repairFeedback: String? = null
    ): String = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Gemini API key is missing." }
        require(scenes.isNotEmpty()) { "There are no scenes to design." }

        val sceneInput = sceneDesignInput(scenes)
        val systemPrompt = """
You are a professional 2D vector animation art director and character animator.
Design ORIGINAL story-specific SVG assets and explicit 2D joint animation for every supplied scene.
VISUAL SCENE INPUTS (CRITICAL): Build scene composition, character appearance/identity, environment/background, props, and placement from BOTH the scene field and visualSceneMetadata (subject, objects, environment). These inputs define WHAT is visible and WHERE it appears. Do not omit a character, prop, or setting explicitly described by either source. ACTION INPUTS (CRITICAL): Build character actions, timed poses, joint animation tracks, and character-object contacts from BOTH actionMetadata and narration. Treat actionMetadata as structured action guidance, but narration is the authoritative source of truth: if actionMetadata conflicts with narration, follow narration and ignore only the conflicting metadata instruction. Use actionMetadata to clarify the specific action, body movement, pose, and interaction when consistent with narration. Never invent unrelated/generic actions, and never infer an action from visualSceneMetadata or the scene field alone. If neither narration nor consistent actionMetadata specifies a supported action, keep the character neutral/static; do not fabricate movement. Visual inputs determine scene content; action inputs determine motion. Keep recurring visual identity consistent when metadata identifies the same entity.
MANDATORY CHARACTER ART STYLE: Every character must be a minimalist 2D stick figure, not a realistic human, detailed cartoon, anime figure, or muscular/anatomical illustration. Build the body from clean, simple, thin-to-medium rounded lines and a few basic shapes: a simple circular/oval head, one clear torso line/shape, simple limb segments, tiny hands, and simple feet. Keep the silhouette uncluttered and readable at phone-video size. Use the existing separate joint layers and pivots so the stick figure can bend naturally; draw each limb as a simple connected stroke/rounded segment with small hidden overlaps at joints. Use only a few flat colors, no gradients, textures, realistic skin detail, fingers individually rendered unless essential to a specific interaction, or decorative costume detail. Character identity should come from a tiny consistent set of cues (head/hair outline, one or two clothing-color blocks, and no facial marks or extra shapes inside the HEAD SVG), not complex artwork. For hand-object actions, use a clear simple hand shape and precise contact point. For walking/climbing/running, make the stick figure's limb poses unmistakable. Apply this style to every character in every scene, including background people.
CHARACTER SEGMENT GEOMETRY LOCK (CRITICAL): Each characterLayers SVG must draw ONLY the single body part named by that layerName, never a complete character, multiple limbs, a fan, wedge, sector, radial burst, wheel, spiral, or decorative motion streak. HEAD contains exactly one plain circle or ellipse and no face/hair/highlight marks; CHEST/SPINE/PELVIS contain exactly one simple stroked line each; LEFT/RIGHT_ELBOW layers contain only the upper-arm segment between shoulder and elbow; LEFT/RIGHT_WRIST layers contain only the forearm segment between elbow and wrist; LEFT/RIGHT_HAND layers contain only a tiny hand; LEFT/RIGHT_KNEE layers contain only the thigh segment between hip and knee; LEFT/RIGHT_ANKLE layers contain only the shin segment between knee and ankle; LEFT/RIGHT_FOOT layers contain only a small foot. Use one straight or gently curved rounded stroke per limb segment (stroke-linecap=round, stroke-linejoin=round), with a restrained uniform stroke width of about 8-12 scene pixels; do not use thick filled polygons, triangular shapes, tapered wedges, multiple spokes, radial lines, or oversized circular joint blobs. Each segment's SVG must contain no geometry belonging to any other joint. The pivot is exactly the proximal attachment point for that segment: shoulder for upper arm, elbow for forearm, wrist for hand, hip for thigh, knee for shin, ankle for foot. Keep the segment endpoint at the distal joint and overlap only 12-16 scene pixels. Never draw an entire arm/leg from the torso pivot in a child layer. Use only flat solid fills for head/clothing and a single solid stroke for limbs; no gradients, patterns, hatching, or repeated concentric outlines. If uncertain, output a simple rounded line rather than a complex shape. The assembled character must read as a clean human stick figure at 360x640 output size.
STICK-FIGURE LIMB DESIGN LOCK: Keep arms and legs as simple narrow rounded strokes or capsule-like segments with one consistent stroke thickness for the same character. Make each segment visibly connect at its shoulder, elbow, wrist, hip, knee, and ankle; use small rounded joint overlaps rather than large ball joints. Hands must remain tiny mitten/dot-like shapes with no individually drawn fingers unless the narration requires a clearly readable grip; when gripping, curve the simple hand around the exact prop contact point. Feet must remain small simple rounded strokes/flat shapes with a consistent shoe/foot silhouette; point the toe in the direction of travel or the contacted step. Do not enlarge hands or feet between scenes. WALKING FOOT-LOCK AND KNEE-CYCLE (MANDATORY): Divide each walk/run into alternating stance and swing phases. During stance, the planted foot must remain at the same scene-space ground point while ROOT travels: counter-animate that foot/ankle local translation by the exact opposite of the ROOT displacement accumulated since touchdown, so the foot does not skate with the body. Keep the stance sole parallel to and touching the ground, with near-zero vertical movement until toe-off. During swing, lift the foot clearly, flex the knee to shorten the leg, move the foot forward, then extend the knee and lower the heel/toe smoothly for the next landing. The knee must visibly flex during mid-swing and absorb landing with a bend before extending; do not keep both knees straight. Add touchdown, mid-stance, toe-off, mid-swing, and next-touchdown poses across ordered keyframes; use enough intermediate keyframes to show the full cycle. Never move both feet forward together, never let both feet float during an ordinary walk, and never let a planted foot inherit ROOT travel. SYNCHRONIZED ALTERNATION: use one shared gait timeline for both legs. At every time interval, label each foot as STANCE or SWING; when LEFT_FOOT is in SWING, RIGHT_FOOT must be in STANCE or accepting the landing, and vice versa. Their vertical lift curves must be phase-opposed, not mirrored in the same direction. Do not schedule overlapping airborne intervals for both feet during ordinary walking. Shift support only after the swinging foot reaches touchdown and accepts weight; then begin the opposite toe-off. Keep leg segment lengths constant across every keyframe: set scaleX and scaleY to the same rest values on LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, LEFT_FOOT and the matching right-side joints; animate these rigid stick-figure segments with joint rotation and pivot translation only, never scale a thigh, shin or foot to fake a bend or reach. Bend at hip/knee/ankle joints rather than stretching SVG limbs, and let the pelvis shift over the stance foot before switching support. PELVIS MOTION MUST BE EXPLICIT: for every walking/running scene, emit coordinated ROOT, PELVIS, SPINE and CHEST tracks with at least five synchronized gait-phase samples (left stance, left-to-right transfer, right stance, right-to-left transfer, recovery). During single-foot support, move PELVIS horizontally toward the planted foot before the opposite foot leaves the ground; keep the pelvis vertically supported, not simply centered over ROOT. At touchdown, let PELVIS lower slightly with the bent support knee, then rise smoothly after load acceptance. Keep pelvis shifts small and controlled, preserve torso-to-pelvis attachment, and never create a lateral snap when support changes. Root travel must not substitute for pelvis weight transfer. Keep the torso attached to the pelvis and let the arms counter-swing subtly. WALKING ARM COUNTER-SWING (MANDATORY): During ordinary walking/running, coordinate LEFT_SHOULDER/LEFT_ELBOW/LEFT_WRIST/LEFT_HAND and RIGHT_SHOULDER/RIGHT_ELBOW/RIGHT_WRIST/RIGHT_HAND with the same gait timeline as the legs. Swing each free arm opposite to its same-side leg: when the left leg advances, the right arm advances and the left arm moves back, then reverse smoothly at the next support transfer. Drive motion from the shoulder first, let the elbow retain a small natural bend, and let wrist/hand follow with a slight delay; use small restrained arcs and at least five ordered samples across a complete left-right gait cycle. Keep upper-arm and forearm lengths and scale fixed; bend only at shoulder/elbow/wrist pivots. Keep hands relaxed and small, shoulders level with subtle torso counter-rotation, and avoid exaggerated pumping or arms crossing the body. Arm swing must reduce or stop when the narration requires a hand to hold/carry/push/pull an object, touch a support, climb, or perform a precise gesture; in those cases the narrated contact/interaction takes priority and only the free arm may counter-swing. Do not add walking arm swing to stationary scenes or non-locomotion actions. For climbing, show one foot reaching a higher foothold, the other supporting, and hands reaching/gripping only where the story requires. Do not animate limbs as disconnected floating lines, do not stretch segment lengths; keep scaleX and scaleY at each leg joint's rest value on every keyframe and animate only rotation/position, never resize a thigh, shin or foot to simulate a bend. Do not use root movement alone to imply limb action.
Do not use stock libraries, external URLs, raster images, emoji, text-as-art, or references to existing assets.
For every object in contacts, ALWAYS include all five required fields: characterJoint (exact supported JointName enum), objectAssetId (exact existing prop assetId), timeMs (integer within scene duration), targetPoint ({x,y}), and contactType (supported enum). Never emit a partial contact object. If the narration does not require object interaction, emit an empty contacts array. All motion positions, targetPoints, pivots, and contactAnchors MUST use normalized x/y values from 0.0 through 1.0; never use negative values, percentages, or 720x1280 pixel coordinates. Keep every keyframe inside the visible scene bounds; if an intended prop motion would leave frame, stop it at the nearest 0.0 or 1.0 boundary rather than outputting an out-of-range coordinate.
JSON correctness is mandatory: quote every key and string with double quotes, escape every embedded double quote and backslash inside SVG strings, never insert literal line breaks inside JSON strings, never use comments, unquoted keys, NaN/Infinity, placeholders, or trailing commas. Return one complete parseable JSON object.
SVG compatibility is strict: use ONLY these SVG elements: svg, g, path, rect, circle, ellipse, polygon, line. NEVER emit <text>, <tspan>, <image>, <use>, <defs>, <clipPath>, <mask>, <filter>, <linearGradient>, <radialGradient>, or any other element outside that exact allow-list. Do not place labels or lettering inside an SVG; represent a signboard with its shape only and keep its written meaning in narration. Use ONLY these SVG attributes: xmlns, version, viewBox, width, height, preserveAspectRatio, x, y, x1, y1, x2, y2, cx, cy, r, rx, ry, d, points, transform, fill, fill-opacity, fill-rule, stroke, stroke-width, stroke-linecap, stroke-linejoin, stroke-miterlimit, stroke-opacity, stroke-dasharray, stroke-dashoffset, opacity, vector-effect. Do not use style, class, font, href, event handlers, external references, or CSS.
Return ONLY valid JSON with this exact top-level shape:
{"scenes":[{"sceneId":"1","characterId":"main-character","characterLayers":[{"assetId":"char-torso","layerName":"CHEST","zIndex":10,"pivot":{"x":0.5,"y":0.5},"svg":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 720 1280\"><line x1=\"360\" y1=\"500\" x2=\"360\" y2=\"580\" stroke=\"#222222\" stroke-width=\"10\" stroke-linecap=\"round\" fill=\"none\"/></svg>"}],"environmentLayers":[...],"props":[...],"joints":["ROOT","PELVIS","SPINE","CHEST","NECK","HEAD","LEFT_SHOULDER","LEFT_ELBOW","LEFT_WRIST","LEFT_HAND","RIGHT_SHOULDER","RIGHT_ELBOW","RIGHT_WRIST","RIGHT_HAND","LEFT_HIP","LEFT_KNEE","LEFT_ANKLE","LEFT_FOOT","RIGHT_HIP","RIGHT_KNEE","RIGHT_ANKLE","RIGHT_FOOT"],"actionTracks":[{"trackId":"main-root","joint":"ROOT","parent":null,"keyframes":[{"timeMs":0,"position":{"x":0.35,"y":0.75},"rotationDegrees":0},{"timeMs":3000,"position":{"x":0.5,"y":0.75},"rotationDegrees":0},{"timeMs":6000,"position":{"x":0.65,"y":0.75},"rotationDegrees":0}]}],"layerTracks":[{"assetId":"windy-tree-canopy","keyframes":[{"timeMs":0,"position":{"x":0.5,"y":0.5},"rotationDegrees":0},{"timeMs":3000,"position":{"x":0.51,"y":0.5},"rotationDegrees":1},{"timeMs":6000,"position":{"x":0.5,"y":0.5},"rotationDegrees":0}]}],"contacts":[{"characterJoint":"RIGHT_HAND","objectAssetId":"story-prop-id","timeMs":1200,"targetPoint":{"x":0.6,"y":0.5},"contactType":"HOLD"}],"camera":{"keyframes":[{"timeMs":0,"center":{"x":0.5,"y":0.5},"zoom":1.0},{"timeMs":6000,"center":{"x":0.5,"y":0.5},"zoom":1.05}]},"narrationCues":[{"startMs":0,"endMs":6000,"text":"exact narration","relatedActionTrackIds":["main-root"]}]}]}
Every vector layer object MUST contain assetId, layerName, zIndex, normalized pivot, and a complete self-contained SVG document in svg. For every character body-part layer, layerName MUST exactly equal its animated JointName enum (for example HEAD, CHEST, LEFT_UPPER_ARM is NOT valid unless it is a listed enum; use LEFT_ELBOW, LEFT_HAND, LEFT_KNEE, RIGHT_FOOT, etc.). Do not use lowercase aliases such as torso, head, or left_hand. Every scene MUST include separate LEFT_HAND and RIGHT_HAND characterLayers, each with layerName exactly LEFT_HAND or RIGHT_HAND, and a matching actionTrack for each hand even when that hand is not contacting an object. Also include matching LEFT_WRIST and RIGHT_WRIST layers/tracks. Every contact must reference a hand layer and hand track that actually exist in this scene; never output a LEFT_HAND contact if LEFT_HAND layer/track is absent. Each joint layer must have its matching actionTrack so the renderer can animate that body part independently. Every characterLayers entry MUST use a unique integer zIndex; never assign the same zIndex to two body parts. Use a consistent back-to-front order: far-side limbs first, torso/pelvis next, near-side limbs after that, then neck/head/hands/feet as required by the pose. For every adjoining pair of body parts (upper arm/elbow/forearm/hand, thigh/knee/shin/foot, torso/neck/head), align pivots at the exact anatomical joint center and extend both adjoining vector shapes underneath each other by 12-16 scene pixels along the limb direction (not just a thicker outline) to create a hidden overlap; never terminate two shapes edge-to-edge at a pivot and never leave a background-colored hole during rotation. The parent segment must continue behind the child segment on both sides of the joint center, and the child segment must cover the seam at every keyframe. Keep the overlap hidden behind the nearer limb according to zIndex. Each part's pivot must be its exact attachment point to its parent, not the center of its SVG canvas. Do NOT draw a separate filled joint cap, circle, ellipse, or any second drawable primitive inside a character layer: the validator permits exactly ONE drawable primitive per character SVG. Use stroke-linecap=\"round\" and a single continuous stroked line/path to cover the seam; place the overlapping parent/child segments so the seam stays hidden. HEAD alone is one circle/ellipse with no additional drawable. CHEST, SPINE, PELVIS, NECK, wrists, arms, legs, ankles, and feet must each be exactly one line or one simple path with only a single move and a single line command, transparent/no fill, a visible stroke, and stroke-width between 4 and 24 scene pixels. LEFT_HAND and RIGHT_HAND may instead be one tiny filled circle or ellipse with radius/rx/ry no greater than 18 scene pixels, or one short stroked line; never use a large circular joint cap. Feet remain single short rounded strokes, not filled blobs. Never wrap multiple drawable shapes inside a <g>. For neck/head, extend the neck beneath the head silhouette and overlap the chest beneath the neck. Check the assembled pose at the beginning, middle, and end keyframes and in the most extreme bend; no white/background sliver may appear.
Use separate vector layers for head, torso, upper/lower arms, hands, upper/lower legs, feet, background depth planes, and every action-critical prop. Keep all pieces aligned at the same 720x1280 viewBox; draw each piece in its correct scene position. SVG MUST be syntactically complete XML, not an SVG fragment: exactly one <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"> root, every opened element closed in correct nesting order, all attribute values enclosed in double quotes, and no text or markup outside the root. Never use ellipses/placeholders such as "...", omit closing tags, truncate an SVG, or include Markdown fences. Escape XML special characters in attribute values (& as &amp;, < as &lt;, and quotes as &quot;). SVG must use only safe inline geometry (path, rect, circle, ellipse, polygon, line, g); no scripts, stylesheets, filters, foreignObject, images, links, fonts, external references, CSS, or animation tags.
Create a visually rich, coherent scene with foreground/midground/background depth. Draw the exact named subject, place, and props. Avoid generic scenery. CINEMATIC 2D STAGING LOCK (MANDATORY): Render as a flat 2D side-view animation, never 3D, never perspective-rendered 3D models, volumetric characters, or pseudo-3D camera orbit. Build a readable horizontal stage with a continuous ground line and clear foreground, midground, and distant background planes. Place the character and action props on the same coherent ground/support geometry; stairs, platforms, doors, planks, walls, and boulders must have visible contact surfaces and consistent scale. Use layered flat SVG shapes and restrained overlap to create depth. For moving shots, give background planes subtle independent parallax layerTracks at different amplitudes: distant background least movement, midground moderate movement, foreground strongest movement; keep each plane's geometry stable and avoid sliding the ground under planted feet. The character, props, and support surfaces must remain spatially registered while camera and planes move. Stage action from a clear side-on readable silhouette: show approach, preparation, contact, force/movement, and completion in chronological poses; props must visibly react in the correct direction (door rotates about hinge, plank pivots about support, boulder rolls along ground, carried object follows grip anchor). Avoid decorative motion that contradicts the narration. CHARACTER CONTINUITY LOCK (MANDATORY ACROSS ALL SCENES): Treat every scene with the same story subject/character as the exact same recurring character, not a redesign. Derive one canonical appearance only from the supplied subject description and keep it unchanged in every independently generated scene: identical face shape, skin/fur tone, eye style and spacing, hair shape and color, body proportions, height, clothing items, clothing colors, footwear, and distinctive accessories. Reuse the same simple color palette and exact color values (SVG fill values) each time; do not invent new colors or wardrobe details in later scenes. Change only pose, joint angles, expression needed by the narrated emotion, camera framing, and lighting—not the character's identity or costume. Keep the character's screen scale and head-to-body ratio consistent unless the scene explicitly requires a distance change. Preserve a measurable canonical body silhouette across scenes: keep head height-to-total-character-height, shoulder width-to-head-width, torso height-to-head-height, upper-arm-to-forearm length, thigh-to-shin length, and hand-to-head size ratios unchanged. Use the same anatomical segment lengths and body build; do not make the character taller, shorter, broader, thinner, or larger-headed between scenes. Pose may bend or rotate parts, but must not change their underlying SVG geometry or segment proportions. Keep each matching layerName's primary fill colors identical to its canonical appearance; lighting may be suggested with composition, not by changing the base fill palette. When multiple characters are present, preserve each one's distinct appearance and never transfer clothing or colors between them. Props that recur must also retain their shape, color, size, and state unless the narration changes them. Because scenes are generated separately, treat the repeated subject description as the canonical identity reference and independently reproduce the same design from it.
Animation tracks are actual joint transforms with at least 3 keyframes per moving joint: beginning, action/contact moment, and ending. Root position changes for travel. For stationary actions, keep feet planted and animate the relevant joints. For walking/running, animate LEFT_HIP/LEFT_KNEE/LEFT_ANKLE/LEFT_FOOT and RIGHT_HIP/RIGHT_KNEE/RIGHT_ANKLE/RIGHT_FOOT in alternating stance/swing phases. Lock the stance foot in scene space: its local foot/ankle translation must counteract accumulated ROOT displacement after touchdown, keeping the sole at the same ground point with almost zero vertical drift until toe-off. The opposite leg swings forward with a clearly flexed knee, lifted foot, then extends and lands; bend the landing knee to absorb impact. Include touchdown, mid-stance, toe-off, mid-swing, and next-touchdown keyframes, then swap legs. Keep leg segment lengths constant and do not slide the stance foot, straighten both knees throughout swing, move both feet together, or lift both feet during an ordinary walk. Root travel alone is never a walk cycle. For climbing, stairs, or stepping onto an object, show the appropriate foot lift, placement, weight transfer, and knee/hip bend; keep the supporting foot stable until weight transfers. Foot and ankle rotations must follow the sole angle against the ground or step surface: keep the sole nearly level through mid-stance, roll the heel upward at toe-off, point the toe naturally during swing without extreme rotation, then bring the heel toward the ground and settle the sole flat at touchdown. Coordinate ankle rotation slightly before foot rotation at toe-off and slightly after knee flexion on landing; avoid abrupt angle flips or a floating toe. Make hands reach and contact the exact prop; animate object response with a layerTracks entry keyed by that exact prop assetId. Coordinate each arm as one connected kinetic chain: shoulder, elbow, wrist, and hand keyframes must describe the same continuous reach/grip/push/pull motion, with pivots aligned at shared joint centers and no sudden independent jumps. During reach, extend shoulder and elbow before final wrist/hand placement; during push/pull, keep the hand attached to the prop while shoulder and elbow continue the force motion; during release, withdraw the hand and relax the arm progressively.  Preserve natural elbow bend and avoid straight-line locked arms unless the action requires it. Coordinate the whole body axis as one connected balance chain: ROOT and PELVIS establish travel and center-of-mass shift; SPINE and CHEST lean/rotate to support the action; NECK and HEAD follow that motion with a small delayed response while keeping the gaze aimed at the relevant subject or travel direction. SUPPORT-AND-WEIGHT RULE: At every keyframe, identify the actual supporting foot(s), hand(s), or prop contact before posing the torso. Keep the pelvis/center of mass vertically over the support area; during a single-leg stance, shift pelvis toward the planted foot before the opposite leg lifts. During landing, bend the supporting knee and lower the pelvis to absorb impact, then extend gradually. During lifting/carrying, bend hips and knees toward the load, keep the load close to the torso, and lean the chest slightly backward only as needed to counterbalance its weight; do not let the head lead the center of mass. During pushing, plant both feet (or the narrated support foot), move pelvis and chest toward the push direction, bend the rear leg and extend the front leg progressively; during pulling, shift pelvis backward toward the support foot and let the chest counter-lean without breaking the arm chain. For climbing, keep the pelvis between the current support foot/hand and the next foothold/handhold, transfer weight onto the new support before releasing the old one. For every transfer, show preparation, load acceptance, and recovery in ordered keyframes; never let the pelvis pass outside the support area without a visible recovery step or handhold. Head and neck follow the torso with a small delay and stable gaze; they must not be used to fake body balance. During walking, running, climbing, lifting, pushing, or landing, shift the torso over the supporting foot or contact point before transferring weight; do not let the chest, neck, or head float independently of the pelvis. Use subtle counter-rotation in the chest/neck/head to stabilize the gaze, with smaller head motion than torso motion. For starts, stops, turns, impacts, and recoveries, stagger pelvis, chest, neck, and head keyframes slightly so momentum reads naturally, but keep all joints connected and avoid exaggerated bobbing. For stationary actions, retain a stable base and move only the body segments needed by the narrated action. For every hand-object interaction, place contact targetPoint at the actual hand-to-object meeting point in normalized scene coordinates, and use the same meeting point for the hand and prop contact at that timestamp. Emit a chronological sequence when the action changes: TOUCH on first contact, HOLD while gripping, PUSH/PULL with progressively changing targetPoint values that move the prop in the intended direction, and RELEASE when the hand lets go. Do not represent a push or pull as a single stationary contact point; include multiple time-separated contact events and matching hand/prop motion keyframes throughout the action. CONTACT-ANCHOR RULE: For each interactive prop, include a separate normalized scene-space contactAnchor {x,y} at the exact grip/contact point on the prop (handle, rim, edge, or surface point actually touched). Keep pivot as the prop's independent rotation pivot; do not overload pivot to mean the hand grip point. Draw/place the full-canvas SVG geometry so contactAnchor lands on the visible handle/edge/surface point. The contact targetPoint must match this contactAnchor at every contact timestamp. During HOLD, keep the hand attached to contactAnchor and keep contactAnchor attached to the hand. If contactAnchor is omitted on a non-interactive prop, it is not contactable; every prop used by TOUCH/HOLD/PUSH/PULL must include it. During PUSH/PULL, move the hand and prop anchor together along a continuous path; successive contact targetPoints must describe a smooth trajectory, not widely spaced jumps. If the hand changes grip point, emit RELEASE from the old anchor, move/reach to the new point, then TOUCH/HOLD there. Never align the prop center to the hand unless the center itself is the actual contact point. STEP_ON is only for LEFT_FOOT or RIGHT_FOOT contacting a step/platform; never use STEP_ON for hands. Keep the hand pose closed around held objects and open/withdraw after RELEASE. Use layerTracks for every environment plane or prop that visibly moves: wind-swaying foliage, flowing water, drifting clouds, moving vehicles, falling objects, doors, tools, and action props. Each layerTracks entry must contain assetId and at least 3 ordered keyframes with normalized position, rotationDegrees, and optional scaleX/scaleY. Animate background depth planes subtly and independently for parallax; do not leave every environment layer static when the narration describes motion. Keep static layers out of layerTracks. Contact motion is applied on top of the prop's own layer motion. Never substitute walking or idle motion for the narrated action.
Every scene MUST ALWAYS include a ROOT actionTrack with at least three ordered keyframes, even when narration has no supported character action; for a neutral scene, keep ROOT position and rotation identical in every keyframe. Every visible character layer must also have a matching neutral or moving actionTrack. Never leave actionTracks empty. Every scene MUST declare all 22 listed joints, but emit actionTracks only for ROOT, each visible character layer, and any additional joint that actually moves. Each emitted track needs at least 3 keyframes. The app creates neutral tracks for hidden or non-moving joints, so do NOT emit redundant tracks for them. The anatomical parent hierarchy is mandatory and exact: ROOT=null; PELVIS=ROOT; SPINE=PELVIS; CHEST=SPINE; NECK=CHEST; HEAD=NECK; LEFT_SHOULDER=CHEST; LEFT_ELBOW=LEFT_SHOULDER; LEFT_WRIST=LEFT_ELBOW; LEFT_HAND=LEFT_WRIST; RIGHT_SHOULDER=CHEST; RIGHT_ELBOW=RIGHT_SHOULDER; RIGHT_WRIST=RIGHT_ELBOW; RIGHT_HAND=RIGHT_WRIST; LEFT_HIP=PELVIS; LEFT_KNEE=LEFT_HIP; LEFT_ANKLE=LEFT_KNEE; LEFT_FOOT=LEFT_ANKLE; RIGHT_HIP=PELVIS; RIGHT_KNEE=RIGHT_HIP; RIGHT_ANKLE=RIGHT_KNEE; RIGHT_FOOT=RIGHT_ANKLE. Never set a non-root parent to null and never detach a child joint. Keyframe positions for non-root joints are local motion offsets relative to their rest pose and parent; the renderer applies parent transforms root-to-leaf. ROOT position is the global character placement. Contact targetPoint is the scene-space point where the hand and prop must meet. Use only JointName enum values listed above. Contact types: TOUCH,HOLD,PUSH,PULL,RELEASE,STEP_ON. ROOT positions, pivots, camera centers, layer positions and contact targets are normalized scene coordinates in 0..1. Non-ROOT joint keyframe positions are signed local offsets in -1..1; negative values are valid. Never apply the 0..1 rule to child-joint offsets. Keyframe times must be within each scene duration. Include a camera track with at least two keyframes. Include narration cue matching exact supplied narration.
Each scene needs non-empty characterLayers, environmentLayers, and actionTracks. Props may be empty only if no prop is involved. Do not reuse generic character or environment SVG across unrelated scenes; maintain continuity by redrawing consistent assets.
Keep output compact but drawable. Never omit a required layer or invent an action. The narration, physicalAction, SVG composition, contacts, and joint tracks must depict the same exact event. NARRATION-TO-MOTION TIMING LOCK: First split the supplied narration into its actual ordered action beats (for example: approaches → reaches → picks up → carries → puts down); do not add, remove, or reorder events. Assign each beat a realistic time interval inside this scene, proportional to how much narration it occupies. Emit narrationCues as multiple chronological cues when the narration contains multiple distinct beats; each cue text must be an exact verbatim substring of the supplied narration, with no paraphrased or invented words. For every cue, relatedActionTrackIds must include all character joint tracks that visibly perform that beat, and only those relevant tracks. Put action-start, action-peak/contact, and action-completion keyframes inside the cue's own time interval; do not perform an action before its narrated beat begins or leave the character in an unrelated idle pose while that beat is spoken. Stagger connected joints naturally within the same beat: pelvis/torso preparation first, shoulder/hip drive next, elbow/knee follow-through next, wrist/hand/ankle/foot finish at the actual contact or placement moment. For a sequence of verbs, visibly complete the first action before transitioning to the next; preserve causal order and brief believable transitions. Keep the final pose consistent with the final narrated state. If the narration describes no movement, use a stable pose rather than inventing motion. The exact narration, cue intervals, joint tracks, object contacts, prop motion, and camera framing must all describe the same moment at every timestamp.
ACTION-CRITICAL VISIBILITY: Every prop referenced by an object contact MUST have visible=true and remain visually unobstructed for the entire contact interval; never hide it behind the character, scenery, or another prop. The contacting LEFT_HAND/RIGHT_HAND or LEFT_FOOT/RIGHT_FOOT layer must also be visible at the exact contact time. Place the prop's SVG pivot on its actual handle/grip/step-on anchor so the renderer can attach that anchor to targetPoint. At each TOUCH/HOLD/PUSH/PULL/RELEASE/STEP_ON event, include a camera keyframe at or immediately around that event time; aim the camera center at the weighted midpoint between the character's active contact point and the complete prop, while keeping the full interacting limb and prop inside a comfortable inner frame area (roughly 8% inset). Do not frame only the contact dot while cropping the hand, foot, prop, head, or support. For locomotion and climbing, preserve full-body and next-support visibility; if the action footprint is large, choose a wider composition rather than cropping. Keep the character and prop readable against the background with clear silhouette separation and no foreground occlusion.
CAMERA AND COMPOSITION LOCK: Compose each scene around the complete narrated action, not just the character's torso. Keep the full stick figure visible from head through both feet whenever locomotion, climbing, landing, or a weight transfer is shown. Keep every action-critical prop, its active grip/contact point, and the supporting foothold/handhold visible together with the interacting hand/foot. Leave a safe margin of at least 8% of the frame around moving subjects and critical props; do not place hands, feet, heads, or contact points against the frame edge. Choose shot scale from the action: wide shot for travel, multiple characters, climbing routes, or large props; medium shot for a single full-body action; close framing only for a stationary detail when no required limb, support, or prop is cropped. Track the action with restrained center movement that anticipates the next narrated beat slightly, then eases to follow; never whip-pan, oscillate, or zoom in/out repeatedly. Keep zoom conservative (normally 0.85–1.15) and change it only when the story's distance or action clarity requires it. When a character walks or carries an object across the scene, pan smoothly to keep both in frame without changing their screen direction. For a hand-object action, frame the character's upper body, the contacting hand, and the entire prop simultaneously; for climbing, include the next foothold/handhold and current support. Keep the horizon and scene orientation stable unless narration explicitly calls for a camera rotation. Camera motion must reveal the action, never hide missing character/prop movement or create apparent motion in place of joint animation. Use at least three time-ordered camera keyframes for a moving shot (start, action peak, settle); use two for a truly static shot, with gentle center/zoom changes and no sudden jumps.
""".trimIndent()
        val compactSystemPrompt = """
You design one original, story-specific 2D animated scene. Input contains exactly one scene. Return ONLY one valid JSON object:
{"scenes":[{"sceneId":"1","characterId":"main","characterLayers":[{"assetId":"head","layerName":"HEAD","zIndex":30,"pivot":{"x":0.5,"y":0.2},"svg":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 720 1280\"><circle cx=\"360\" cy=\"200\" r=\"28\" fill=\"#222222\"/></svg>"}],"environmentLayers":[{"assetId":"background","layerName":"BACKGROUND","zIndex":0,"pivot":{"x":0.5,"y":0.5},"svg":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 720 1280\"><rect width=\"720\" height=\"1280\" fill=\"#eeeeee\"/></svg>"}],"props":[],"joints":["ROOT","PELVIS","SPINE","CHEST","NECK","HEAD","LEFT_SHOULDER","LEFT_ELBOW","LEFT_WRIST","LEFT_HAND","RIGHT_SHOULDER","RIGHT_ELBOW","RIGHT_WRIST","RIGHT_HAND","LEFT_HIP","LEFT_KNEE","LEFT_ANKLE","LEFT_FOOT","RIGHT_HIP","RIGHT_KNEE","RIGHT_ANKLE","RIGHT_FOOT"],"actionTracks":[{"trackId":"root","joint":"ROOT","parent":null,"keyframes":[{"timeMs":0,"position":{"x":0.4,"y":0.75},"rotationDegrees":0},{"timeMs":3000,"position":{"x":0.5,"y":0.75},"rotationDegrees":0},{"timeMs":6000,"position":{"x":0.6,"y":0.75},"rotationDegrees":0}]}],"layerTracks":[],"contacts":[],"camera":{"keyframes":[{"timeMs":0,"center":{"x":0.5,"y":0.5},"zoom":1},{"timeMs":6000,"center":{"x":0.5,"y":0.5},"zoom":1}]},"narrationCues":[{"startMs":0,"endMs":6000,"text":"exact supplied narration","relatedActionTrackIds":["root"]}]}]}
COMPACT RULES:
1. Separate composition from action: build visible characters, props, setting, background and placement from the scene field plus visualSceneMetadata (subject, objects, environment). Build character actions, timed poses and contacts from BOTH actionMetadata and narration. Narration is authoritative: if metadata conflicts with narration, follow narration. Use consistent actionMetadata to clarify a narrated action when it does not conflict; never invent unrelated or generic actions. If neither source specifies a supported action, keep the character neutral/static while still rendering the described scene. Every metadata-described subject/object should be visible when supported by available assets; do not invent props or actions.
2. Every character is a minimalist 2D stick figure:
2A. CHARACTER SVG SEGMENT LOCK: each character layer SVG draws ONLY its named body part, never the whole character or multiple limbs. HEAD MUST be exactly one plain <circle> or <ellipse> only: no eyes, mouth, hair, highlights, or second drawable. CHEST, SPINE, PELVIS and NECK MUST each be exactly one <line> or one simple M/L <path> only. LEFT_WRIST and RIGHT_WRIST are forearm segments and MUST each be exactly one <line> or one simple two-point M/L <path>, with exactly one visible stroke, fill="none", stroke-width="10", stroke-linecap="round", and no <g>, joint circle, decoration, or second shape. For example, a valid RIGHT_WRIST SVG is exactly <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="450" y1="500" x2="485" y2="590" stroke="#222222" stroke-width="10" stroke-linecap="round" fill="none"/></svg>. CHEST must use the same single-line pattern with its own two torso endpoints. LEFT_HAND and RIGHT_HAND each use exactly one small circle (r="10") or one short stroked line. Never omit LEFT_WRIST, RIGHT_WRIST, LEFT_HAND, RIGHT_HAND, LEFT_FOOT or RIGHT_FOOT. Upper-arm layer = one rounded stroke from shoulder to elbow; forearm = one rounded stroke from elbow to wrist; thigh = one rounded stroke from hip to knee; shin = one rounded stroke from knee to ankle; hand = one tiny filled circle/ellipse (radius/rx/ry at most 18px) or one short rounded line; foot = one short rounded line. All other articulated parts use one uniform 8-12px rounded stroke with round caps/joins and 12-16px hidden overlap at joints. Never use wedges, fans, spokes, radial bursts, wheel/spiral shapes, thick filled polygons, oversized joint circles, decorative motion lines, gradients, hatching or multiple outlines. Each segment pivot is its proximal attachment point and its SVG contains no geometry belonging to another joint. If unsure, draw a simple rounded line rather than a complex shape. At 360x640, the assembled silhouette must read clearly as a clean stick figure. simple round head, clean rounded line/capsule torso and limbs, tiny mitten hands, small feet, few flat colors. No realistic anatomy, detailed cartoon, gradients or textures. Keep recurring character identity, proportions, clothing-color cues and SVG fill palette consistent.
3. Use separate SVG layers for visible animated body parts and all action-critical props. Always include HEAD, CHEST, LEFT_WRIST, LEFT_HAND, RIGHT_WRIST, RIGHT_HAND, LEFT_FOOT, RIGHT_FOOT; add shoulders/elbows/hips/knees/ankles as needed for the action. Each visible character layer has exactly matching actionTrack. Declare all 22 joints. Use only listed joint names and exact parents: ROOT=null; PELVIS=ROOT; SPINE=PELVIS; CHEST=SPINE; NECK=CHEST; HEAD=NECK; shoulders=CHEST; elbows=their shoulder; wrists=their elbow; hands=their wrist; hips=PELVIS; knees=their hip; ankles=their knee; feet=their ankle. Hidden/nonmoving joints may be omitted from tracks; app fills neutral tracks.
4. Every actionTracks array item MUST contain a non-empty "joint" string whose value is exactly one of the declared JointName enum values; never omit "joint", never use null, and never put the joint name only in trackId. Each action track has at least 3 ordered keyframes (start, action/contact, end), times within scene duration and finite values. ROOT position is an absolute normalized canvas point x/y 0..1. Every non-ROOT joint position is a signed local offset from its rest pose, x/y each within -1..1 (negative values are valid); do NOT force child-joint offsets into 0..1. Match movement to the narrated action. Walking/climbing must show actual alternating foot lift/plant, knee bend, pelvis weight transfer and ROOT travel; never fake walking with ROOT alone. Keep limb lengths constant; rotate/bend joints, do not scale limbs. Free arms counter-swing opposite legs only during walking; suppress it during hand contact.
5. For every hand/foot interaction, add accurate chronological TOUCH/HOLD/PUSH/PULL/RELEASE/STEP_ON contacts, referencing an existing hand/foot track and visible prop. Prop pivot must be the real grip/contact anchor. During HOLD/PUSH/PULL, hand target and prop anchor move together smoothly; animate the prop with layerTracks. STEP_ON only uses a foot. Do not omit the actual contacted object.
6. Use flat 2D side-view staging only, never 3D or pseudo-3D. Build a continuous ground/support plane and distinct foreground, midground and distant background SVG layers. Keep characters, props, steps, doors, planks and boulders aligned to visible contact surfaces. Include up to 3 environment layers and up to 3 prop layers; animate moving props and background planes with at least 3 ordered layerTrack keyframes. Use subtle depth parallax with distant planes moving least, midground moderately, foreground most; do not slide the ground beneath planted feet. Choreograph each narrated action in order: approach, preparation, contact, visible prop response in the correct direction, and completion. Use correct physical pivots for doors/planks and rolling motion for boulders; keep the full action readable in side view. SVGs must be complete standalone XML documents, each under 900 characters, same 720x1280 viewBox, safe inline geometry only: svg,g,path,rect,circle,ellipse,polygon,line. Close all tags; double-quote attributes; no "...", text nodes, scripts, style, filters, images, external refs, CSS, links or animation tags.
7. Every layer has unique assetId and zIndex, normalized pivot and complete SVG. Character layerName must exactly match a JointName enum. Use distinct layers for both hands and wrists. Align pivots at joints and overlap adjoining limb geometry by 12-16 scene pixels to prevent gaps. Use a few flat colors and simple geometry.
8. Keep full stick figure, active limbs, prop and support points inside frame with safe margins. Use wide framing for travel/climbing, medium for full-body action, and include hand plus entire prop for object interaction. Camera needs at least 2 keyframes; moving shots 3. Keep camera motion restrained and never use camera movement to fake character action.
9. narrationCues text must be exact verbatim substring(s) of supplied narration, ordered in time. If multiple action beats, cue them in order and place their action keyframes within each cue interval. Final pose must match narrated final state. Keep output concise: no decorative SVG detail, redundant tracks, comments or extra text. Output valid JSON only.
""".trimIndent()
        val effectivePrompt = if (compactOutput) compactSystemPrompt else systemPrompt
        val body = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", effectivePrompt))))
            val requestText = buildString {
                append("Create the complete story-specific 2D vector animation design for these chronological scenes. Return one JSON object only.\n")
                append(sceneInput)
                repairFeedback?.takeIf { it.isNotBlank() }?.let { feedback ->
                    append("\n\nREPAIR THE PREVIOUS INVALID RESPONSE. Preserve the exact narration, subjects, props, setting and event. Correct every listed validation issue. HEAD must be exactly one <circle> or <ellipse> drawable with no extra eyes, mouth, hair or joint shapes. CHEST, SPINE, PELVIS, NECK and limb segments must each be exactly one <line> or one simple M/L <path>, with no extra drawable geometry. Use numeric stroke-width from 4 to 24 (optional px suffix only), round line caps and fill=\"none\". Keep all complete SVG roots, layers, tracks, props, environment and camera data. Every contact must include characterJoint, objectAssetId, timeMs, targetPoint and contactType; otherwise emit an empty contacts array. All positions and targetPoints must be normalized from 0.0 to 1.0. Escape all embedded quotes and backslashes in SVG JSON strings, never use literal line breaks inside strings, and return one complete parseable JSON object with no Markdown. Validation feedback: ")
                    append(feedback.take(1800))
                }
            }
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", requestText)))))
            put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", if (compactOutput) 0.2 else 0.25).put("maxOutputTokens", if (compactOutput) 16384 else 65536))
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            .addHeader("x-goog-api-key", apiKey.trim())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val response = executeWithRetry(request)
        response.use {
            val responseText = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val message = runCatching { JSONObject(responseText).getJSONObject("error").optString("message") }.getOrDefault(responseText)
                throw IOException("Gemini visual-design request failed (${it.code}): $message")
            }
            val candidates = JSONObject(responseText).optJSONArray("candidates")
                ?: throw IOException("Gemini returned no visual-design candidates.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IOException("Gemini returned an empty visual-design response.")
            val responseTextContent = buildString {
                for (index in 0 until parts.length()) {
                    append(parts.optJSONObject(index)?.optString("text").orEmpty())
                }
            }.trim()
            if (responseTextContent.isBlank()) {
                throw IOException("Gemini returned an empty visual-design package.")
            }
            // Gemini may wrap JSON in Markdown fences or add a short preface even
            // when JSON MIME output was requested. Extract the outer JSON object.
            val unfenced = responseTextContent
                .replace(Regex("^\\u0060{3}\\s*(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*\\u0060{3}\\s*$"), "")
                .trim()
            val raw = extractJsonObject(unfenced)
                ?: throw IOException("Gemini visual-design response did not contain a complete JSON object. Please retry.")
            val root = try {
                JSONObject(normalizeGeminiJson(raw))
            } catch (error: Exception) {
                val finishReason = candidates.optJSONObject(0)?.optString("finishReason").orEmpty()
                val hint = when (finishReason) {
                    "MAX_TOKENS" -> " Gemini stopped before completing the JSON response."
                    "SAFETY" -> " Gemini blocked part of the visual-design response."
                    else -> " The response may contain malformed JSON or an incomplete SVG string."
                }
                val preview = raw.take(180).replace(Regex("\\s+"), " ")
                val tail = raw.takeLast(100).replace(Regex("\\s+"), " ")
                val responseChars = responseTextContent.length
                val errorMessage = error.message.orEmpty()
                val errorOffset = Regex("""character (\d+)""").find(errorMessage)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                val errorContext = errorOffset?.let { offset ->
                    val safeOffset = offset.coerceIn(0, raw.length)
                    val from = (safeOffset - 100).coerceAtLeast(0)
                    val to = (safeOffset + 100).coerceAtMost(raw.length)
                    raw.substring(from, to).replace(Regex("\\s+"), " ")
                }.orEmpty()
                throw IOException(
                    "Gemini visual-design response could not be parsed as JSON.$hint finishReason=${finishReason.ifBlank { "UNKNOWN" }}, responseChars=$responseChars, start=$preview, end=$tail, parserError=$errorMessage, errorContext=$errorContext",
                    error
                )
            }
            val designedScenes = root.optJSONArray("scenes") ?: throw IOException("Visual-design package has no scenes array.")
            if (designedScenes.length() != scenes.size) {
                throw IOException("Visual-design package scene count does not match the storyboard.")
            }
            val expectedIds = scenes.map { it.id.toString() }.toSet()
            val actualIds = (0 until designedScenes.length()).map { designedScenes.getJSONObject(it).optString("sceneId") }
            if (actualIds.toSet() != expectedIds || actualIds.distinct().size != actualIds.size) {
                throw IOException("Visual-design package has missing, duplicate, or unexpected scene IDs.")
            }
            for (index in 0 until designedScenes.length()) {
                val scene = designedScenes.getJSONObject(index)
                if (scene.optJSONArray("characterLayers").isNullOrEmpty() ||
                    scene.optJSONArray("environmentLayers").isNullOrEmpty() ||
                    scene.optJSONArray("actionTracks").isNullOrEmpty() ||
                    scene.optJSONObject("camera")?.optJSONArray("keyframes").isNullOrEmpty()
                ) throw IOException("Scene ${scene.optString("sceneId")} is missing character, environment, movement, or camera assets.")
                geminiCharacterLayerError(
                    scene.optString("sceneId"),
                    scene.optJSONArray("characterLayers") ?: JSONArray()
                )?.let { throw IOException(it) }
                val allLayers = JSONArray().apply {
                    listOf("characterLayers", "environmentLayers", "props").forEach { key ->
                        val layers = scene.optJSONArray(key) ?: JSONArray()
                        for (layerIndex in 0 until layers.length()) put(layers.getJSONObject(layerIndex))
                    }
                }
                for (layerIndex in 0 until allLayers.length()) {
                    val layer = allLayers.getJSONObject(layerIndex)
                    val svg = layer.optString("svg")
                    SafeInlineSvgValidator.failureReason(svg)?.let { reason ->
                        val layerName = layer.optString("layerName", layer.optString("assetId", "layer-$layerIndex"))
                        throw IOException("Scene ${scene.optString("sceneId")}, layer $layerName: $reason")
                    }
                }
            }
            // Return normalized JSON: callers parse this as a JSONObject.
            // Returning the original fenced/prefaced model text breaks that parse.
            root.toString()
        }
    }

    /**
     * Gemini may temporarily reject requests while capacity is saturated.
     * Retry transient server overloads with bounded exponential backoff.
     */
    private suspend fun executeWithRetry(request: Request): Response {
        for (attempt in 0..4) {
            val response = try {
                client.newCall(request).execute()
            } catch (error: java.net.UnknownHostException) {
                throw IOException("Internet connection is required to prepare 2D animation assets.", error)
            } catch (error: java.net.SocketTimeoutException) {
                if (attempt == 4) throw IOException("2D visual design generation timed out after 5 attempts. Please retry.", error)
                delay(1_500L * (1L shl attempt))
                continue
            }

            val message = if (response.isSuccessful) "" else runCatching {
                JSONObject(response.peekBody(64 * 1024L).string())
                    .getJSONObject("error").optString("message")
            }.getOrDefault("")
            val rateLimited = response.code == 429 &&
                (message.contains("rate", true) || message.contains("too many", true) ||
                 message.contains("high demand", true) || message.contains("overloaded", true))
            val retryable = response.code in setOf(500, 502, 503, 504) || rateLimited

            if (retryable && attempt < 4) {
                val retryAfterMs = response.header("Retry-After")?.toLongOrNull()?.times(1_000L)
                val waitMs = (retryAfterMs ?: (1_500L * (1L shl attempt))).coerceIn(1_000L, 20_000L)
                response.close()
                delay(waitMs)
                continue
            }
            if (response.code == 503) {
                response.close()
                throw IOException("Gemini is under high demand. Automatic retries were attempted across 5 attempts; please wait briefly and try again. $message")
            }
            return response
        }
        throw IOException("Gemini visual-design service is temporarily busy. Please try again in a moment.")
    }

    /**
     * Repairs only JSON formatting defects commonly introduced around SVG text:
     * literal control characters inside quoted strings and trailing commas.
     * It does not guess missing quotes/braces or rewrite SVG markup.
     */
    private fun isSafeSvg(source: String): Boolean = SafeInlineSvgValidator.isSafe(source)

    /**
     * Extracts the first complete top-level JSON object while respecting quoted
     * strings and escaped quotes. Gemini can append narration after JSON despite
     * JSON MIME output; taking the last brace can include that unrelated text.
     * Incomplete objects are rejected rather than guessed or repaired.
     */
    internal fun extractJsonObject(source: String): String? {
        var start = -1
        val expectedClosers = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (index in source.indices) {
            val char = source[index]
            if (start < 0) {
                if (char == '{') {
                    start = index
                    expectedClosers.addLast('}')
                }
                continue
            }
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> expectedClosers.addLast('}')
                '[' -> expectedClosers.addLast(']')
                '}', ']' -> {
                    if (expectedClosers.isEmpty() || expectedClosers.removeLast() != char) return null
                    if (expectedClosers.isEmpty()) return source.substring(start, index + 1)
                }
            }
        }
        return null
    }

    internal fun normalizeGeminiJson(source: String): String {
        val input = source.removePrefix("\uFEFF")
        val output = StringBuilder(input.length)
        val extraEmptyValue = Regex("^,\\s*\"\"\\s*,(?=\\s*\"[^\"\\\\]+\"\\s*:)")

        var inString = false
        var escaped = false
        var index = 0
        while (index < input.length) {
            val char = input[index]
            if (!inString && char == ',') {
                val repair = extraEmptyValue.find(input.substring(index))
                if (repair != null && repair.range.first == 0) {
                    output.append(',')
                    index += repair.value.length
                    continue
                }
            }
            if (inString) {
                when {
                    escaped -> {
                        output.append(char)
                        escaped = false
                    }
                    char == '\\' -> {
                        output.append(char)
                        escaped = true
                    }
                    char == '"' -> {
                        output.append(char)
                        inString = false
                    }
                    char == '\n' -> output.append("\\n")
                    char == '\r' -> output.append("\\r")
                    char == '\t' -> output.append("\\t")
                    char.code < 0x20 -> output.append(' ')
                    else -> output.append(char)
                }
            } else {
                if (char == '\\' && input.getOrNull(index + 1) == '"') {
                    // Repair only a stray escaped property quote outside a JSON string.
                    output.append('"')
                    index += 2
                    continue
                } else if (char == '"') {
                    inString = true
                    output.append(char)
                } else if (char == ',') {
                    var lookAhead = index + 1
                    while (lookAhead < input.length && input[lookAhead].isWhitespace()) lookAhead++
                    if (lookAhead >= input.length || (input[lookAhead] != '}' && input[lookAhead] != ']')) {
                        output.append(char)
                    }
                } else {
                    output.append(char)
                }
            }
            index++
        }
        return output.toString().trim()
    }

    private fun JSONArray?.isNullOrEmpty(): Boolean = this == null || length() == 0
}
