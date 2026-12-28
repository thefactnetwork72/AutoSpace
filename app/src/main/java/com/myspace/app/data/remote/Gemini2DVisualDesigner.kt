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

    suspend fun design(apiKey: String, scenes: List<Scene>, compactOutput: Boolean = false): String = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Gemini API key is missing." }
        require(scenes.isNotEmpty()) { "There are no scenes to design." }

        val sceneInput = JSONArray().apply {
            scenes.forEach { scene ->
                put(JSONObject().apply {
                    put("sceneId", scene.id.toString())
                    put("durationMs", scene.durationSec * 1000L)
                    put("narration", scene.narration)
                    put("visualDescription", scene.visualPrompt)
                    put("subject", scene.subjectDescription)
                    put("physicalAction", scene.actionDescription)
                    put("objects", JSONArray(scene.objectDescriptions))
                    put("environment", scene.environmentDescription)
                })
            }
        }
        val systemPrompt = """
You are a professional 2D vector animation art director and character animator.
Design ORIGINAL story-specific SVG assets and explicit 2D joint animation for every supplied scene.
MANDATORY CHARACTER ART STYLE: Every character must be a minimalist 2D stick figure, not a realistic human, detailed cartoon, anime figure, or muscular/anatomical illustration. Build the body from clean, simple, thin-to-medium rounded lines and a few basic shapes: a simple circular/oval head, one clear torso line/shape, simple limb segments, tiny hands, and simple feet. Keep the silhouette uncluttered and readable at phone-video size. Use the existing separate joint layers and pivots so the stick figure can bend naturally; draw each limb as a simple connected stroke/rounded segment with small hidden overlaps at joints. Use only a few flat colors, no gradients, textures, realistic skin detail, fingers individually rendered unless essential to a specific interaction, or decorative costume detail. Character identity should come from a tiny consistent set of cues (head/hair outline, one or two clothing-color blocks, and simple face marks), not complex artwork. For hand-object actions, use a clear simple hand shape and precise contact point. For walking/climbing/running, make the stick figure's limb poses unmistakable. Apply this style to every character in every scene, including background people.
STICK-FIGURE LIMB DESIGN LOCK: Keep arms and legs as simple narrow rounded strokes or capsule-like segments with one consistent stroke thickness for the same character. Make each segment visibly connect at its shoulder, elbow, wrist, hip, knee, and ankle; use small rounded joint overlaps rather than large ball joints. Hands must remain tiny mitten/dot-like shapes with no individually drawn fingers unless the narration requires a clearly readable grip; when gripping, curve the simple hand around the exact prop contact point. Feet must remain small simple rounded strokes/flat shapes with a consistent shoe/foot silhouette; point the toe in the direction of travel or the contacted step. Do not enlarge hands or feet between scenes. WALKING FOOT-LOCK AND KNEE-CYCLE (MANDATORY): Divide each walk/run into alternating stance and swing phases. During stance, the planted foot must remain at the same scene-space ground point while ROOT travels: counter-animate that foot/ankle local translation by the exact opposite of the ROOT displacement accumulated since touchdown, so the foot does not skate with the body. Keep the stance sole parallel to and touching the ground, with near-zero vertical movement until toe-off. During swing, lift the foot clearly, flex the knee to shorten the leg, move the foot forward, then extend the knee and lower the heel/toe smoothly for the next landing. The knee must visibly flex during mid-swing and absorb landing with a bend before extending; do not keep both knees straight. Add touchdown, mid-stance, toe-off, mid-swing, and next-touchdown poses across ordered keyframes; use enough intermediate keyframes to show the full cycle. Never move both feet forward together, never let both feet float during an ordinary walk, and never let a planted foot inherit ROOT travel. SYNCHRONIZED ALTERNATION: use one shared gait timeline for both legs. At every time interval, label each foot as STANCE or SWING; when LEFT_FOOT is in SWING, RIGHT_FOOT must be in STANCE or accepting the landing, and vice versa. Their vertical lift curves must be phase-opposed, not mirrored in the same direction. Do not schedule overlapping airborne intervals for both feet during ordinary walking. Shift support only after the swinging foot reaches touchdown and accepts weight; then begin the opposite toe-off. Keep leg segment lengths constant across every keyframe: set scaleX and scaleY to the same rest values on LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, LEFT_FOOT and the matching right-side joints; animate these rigid stick-figure segments with joint rotation and pivot translation only, never scale a thigh, shin or foot to fake a bend or reach. Bend at hip/knee/ankle joints rather than stretching SVG limbs, and let the pelvis shift over the stance foot before switching support. PELVIS MOTION MUST BE EXPLICIT: for every walking/running scene, emit coordinated ROOT, PELVIS, SPINE and CHEST tracks with at least five synchronized gait-phase samples (left stance, left-to-right transfer, right stance, right-to-left transfer, recovery). During single-foot support, move PELVIS horizontally toward the planted foot before the opposite foot leaves the ground; keep the pelvis vertically supported, not simply centered over ROOT. At touchdown, let PELVIS lower slightly with the bent support knee, then rise smoothly after load acceptance. Keep pelvis shifts small and controlled, preserve torso-to-pelvis attachment, and never create a lateral snap when support changes. Root travel must not substitute for pelvis weight transfer. Keep the torso attached to the pelvis and let the arms counter-swing subtly. WALKING ARM COUNTER-SWING (MANDATORY): During ordinary walking/running, coordinate LEFT_SHOULDER/LEFT_ELBOW/LEFT_WRIST/LEFT_HAND and RIGHT_SHOULDER/RIGHT_ELBOW/RIGHT_WRIST/RIGHT_HAND with the same gait timeline as the legs. Swing each free arm opposite to its same-side leg: when the left leg advances, the right arm advances and the left arm moves back, then reverse smoothly at the next support transfer. Drive motion from the shoulder first, let the elbow retain a small natural bend, and let wrist/hand follow with a slight delay; use small restrained arcs and at least five ordered samples across a complete left-right gait cycle. Keep upper-arm and forearm lengths and scale fixed; bend only at shoulder/elbow/wrist pivots. Keep hands relaxed and small, shoulders level with subtle torso counter-rotation, and avoid exaggerated pumping or arms crossing the body. Arm swing must reduce or stop when the narration requires a hand to hold/carry/push/pull an object, touch a support, climb, or perform a precise gesture; in those cases the narrated contact/interaction takes priority and only the free arm may counter-swing. Do not add walking arm swing to stationary scenes or non-locomotion actions. For climbing, show one foot reaching a higher foothold, the other supporting, and hands reaching/gripping only where the story requires. Do not animate limbs as disconnected floating lines, do not stretch segment lengths; keep scaleX and scaleY at each leg joint's rest value on every keyframe and animate only rotation/position, never resize a thigh, shin or foot to simulate a bend. Do not use root movement alone to imply limb action.
Do not use stock libraries, external URLs, raster images, emoji, text-as-art, or references to existing assets.
Return ONLY valid JSON with this exact top-level shape:
{"scenes":[{"sceneId":"1","characterId":"main-character","characterLayers":[{"assetId":"char-torso","layerName":"CHEST","zIndex":10,"pivot":{"x":0.5,"y":0.5},"svg":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 720 1280\"><circle cx="360" cy="640" r="24" fill="#222222"/></svg>"}],"environmentLayers":[...],"props":[...],"joints":["ROOT","PELVIS","SPINE","CHEST","NECK","HEAD","LEFT_SHOULDER","LEFT_ELBOW","LEFT_WRIST","LEFT_HAND","RIGHT_SHOULDER","RIGHT_ELBOW","RIGHT_WRIST","RIGHT_HAND","LEFT_HIP","LEFT_KNEE","LEFT_ANKLE","LEFT_FOOT","RIGHT_HIP","RIGHT_KNEE","RIGHT_ANKLE","RIGHT_FOOT"],"actionTracks":[{"trackId":"main-root","joint":"ROOT","parent":null,"keyframes":[{"timeMs":0,"position":{"x":0.35,"y":0.75},"rotationDegrees":0},{"timeMs":3000,"position":{"x":0.5,"y":0.75},"rotationDegrees":0},{"timeMs":6000,"position":{"x":0.65,"y":0.75},"rotationDegrees":0}]}],"layerTracks":[{"assetId":"windy-tree-canopy","keyframes":[{"timeMs":0,"position":{"x":0.5,"y":0.5},"rotationDegrees":0},{"timeMs":3000,"position":{"x":0.51,"y":0.5},"rotationDegrees":1},{"timeMs":6000,"position":{"x":0.5,"y":0.5},"rotationDegrees":0}]}],"contacts":[{"characterJoint":"RIGHT_HAND","objectAssetId":"story-prop-id","timeMs":1200,"targetPoint":{"x":0.6,"y":0.5},"contactType":"HOLD"}],"camera":{"keyframes":[{"timeMs":0,"center":{"x":0.5,"y":0.5},"zoom":1.0},{"timeMs":6000,"center":{"x":0.5,"y":0.5},"zoom":1.05}]},"narrationCues":[{"startMs":0,"endMs":6000,"text":"exact narration","relatedActionTrackIds":["main-root"]}]}]}
Every vector layer object MUST contain assetId, layerName, zIndex, normalized pivot, and a complete self-contained SVG document in svg. For every character body-part layer, layerName MUST exactly equal its animated JointName enum (for example HEAD, CHEST, LEFT_UPPER_ARM is NOT valid unless it is a listed enum; use LEFT_ELBOW, LEFT_HAND, LEFT_KNEE, RIGHT_FOOT, etc.). Do not use lowercase aliases such as torso, head, or left_hand. Every scene MUST include separate LEFT_HAND and RIGHT_HAND characterLayers, each with layerName exactly LEFT_HAND or RIGHT_HAND, and a matching actionTrack for each hand even when that hand is not contacting an object. Also include matching LEFT_WRIST and RIGHT_WRIST layers/tracks. Every contact must reference a hand layer and hand track that actually exist in this scene; never output a LEFT_HAND contact if LEFT_HAND layer/track is absent. Each joint layer must have its matching actionTrack so the renderer can animate that body part independently. Every characterLayers entry MUST use a unique integer zIndex; never assign the same zIndex to two body parts. Use a consistent back-to-front order: far-side limbs first, torso/pelvis next, near-side limbs after that, then neck/head/hands/feet as required by the pose. For every adjoining pair of body parts (upper arm/elbow/forearm/hand, thigh/knee/shin/foot, torso/neck/head), align pivots at the exact anatomical joint center and extend both adjoining vector shapes underneath each other by 12-16 scene pixels along the limb direction (not just a thicker outline) to create a hidden overlap; never terminate two shapes edge-to-edge at a pivot and never leave a background-colored hole during rotation. The parent segment must continue behind the child segment on both sides of the joint center, and the child segment must cover the seam at every keyframe. Keep the overlap hidden behind the nearer limb according to zIndex. Each part's pivot must be its exact attachment point to its parent, not the center of its SVG canvas. Draw a filled rounded joint cap matching the body-part color at elbows, knees, shoulders, wrists, ankles, and hips; the cap must cover the seam without appearing as a separate ball. For neck/head, extend the neck beneath the head silhouette and overlap the chest beneath the neck. Check the assembled pose at the beginning, middle, and end keyframes and in the most extreme bend; no white/background sliver may appear.
Use separate vector layers for head, torso, upper/lower arms, hands, upper/lower legs, feet, background depth planes, and every action-critical prop. Keep all pieces aligned at the same 720x1280 viewBox; draw each piece in its correct scene position. SVG MUST be syntactically complete XML, not an SVG fragment: exactly one <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"> root, every opened element closed in correct nesting order, all attribute values enclosed in double quotes, and no text or markup outside the root. Never use ellipses/placeholders such as "...", omit closing tags, truncate an SVG, or include Markdown fences. Escape XML special characters in attribute values (& as &amp;, < as &lt;, and quotes as &quot;). SVG must use only safe inline geometry (path, rect, circle, ellipse, polygon, line, g); no scripts, stylesheets, filters, foreignObject, images, links, fonts, external references, CSS, or animation tags.
Create a visually rich, coherent scene with foreground/midground/background depth. Draw the exact named subject, place, and props. Avoid generic scenery. CHARACTER CONTINUITY LOCK (MANDATORY ACROSS ALL SCENES): Treat every scene with the same story subject/character as the exact same recurring character, not a redesign. Derive one canonical appearance only from the supplied subject description and keep it unchanged in every independently generated scene: identical face shape, skin/fur tone, eye style and spacing, hair shape and color, body proportions, height, clothing items, clothing colors, footwear, and distinctive accessories. Reuse the same simple color palette and exact color values (SVG fill values) each time; do not invent new colors or wardrobe details in later scenes. Change only pose, joint angles, expression needed by the narrated emotion, camera framing, and lighting—not the character's identity or costume. Keep the character's screen scale and head-to-body ratio consistent unless the scene explicitly requires a distance change. Preserve a measurable canonical body silhouette across scenes: keep head height-to-total-character-height, shoulder width-to-head-width, torso height-to-head-height, upper-arm-to-forearm length, thigh-to-shin length, and hand-to-head size ratios unchanged. Use the same anatomical segment lengths and body build; do not make the character taller, shorter, broader, thinner, or larger-headed between scenes. Pose may bend or rotate parts, but must not change their underlying SVG geometry or segment proportions. Keep each matching layerName's primary fill colors identical to its canonical appearance; lighting may be suggested with composition, not by changing the base fill palette. When multiple characters are present, preserve each one's distinct appearance and never transfer clothing or colors between them. Props that recur must also retain their shape, color, size, and state unless the narration changes them. Because scenes are generated separately, treat the repeated subject description as the canonical identity reference and independently reproduce the same design from it.
Animation tracks are actual joint transforms with at least 3 keyframes per moving joint: beginning, action/contact moment, and ending. Root position changes for travel. For stationary actions, keep feet planted and animate the relevant joints. For walking/running, animate LEFT_HIP/LEFT_KNEE/LEFT_ANKLE/LEFT_FOOT and RIGHT_HIP/RIGHT_KNEE/RIGHT_ANKLE/RIGHT_FOOT in alternating stance/swing phases. Lock the stance foot in scene space: its local foot/ankle translation must counteract accumulated ROOT displacement after touchdown, keeping the sole at the same ground point with almost zero vertical drift until toe-off. The opposite leg swings forward with a clearly flexed knee, lifted foot, then extends and lands; bend the landing knee to absorb impact. Include touchdown, mid-stance, toe-off, mid-swing, and next-touchdown keyframes, then swap legs. Keep leg segment lengths constant and do not slide the stance foot, straighten both knees throughout swing, move both feet together, or lift both feet during an ordinary walk. Root travel alone is never a walk cycle. For climbing, stairs, or stepping onto an object, show the appropriate foot lift, placement, weight transfer, and knee/hip bend; keep the supporting foot stable until weight transfers. Foot and ankle rotations must follow the sole angle against the ground or step surface: keep the sole nearly level through mid-stance, roll the heel upward at toe-off, point the toe naturally during swing without extreme rotation, then bring the heel toward the ground and settle the sole flat at touchdown. Coordinate ankle rotation slightly before foot rotation at toe-off and slightly after knee flexion on landing; avoid abrupt angle flips or a floating toe. Make hands reach and contact the exact prop; animate object response with a layerTracks entry keyed by that exact prop assetId. Coordinate each arm as one connected kinetic chain: shoulder, elbow, wrist, and hand keyframes must describe the same continuous reach/grip/push/pull motion, with pivots aligned at shared joint centers and no sudden independent jumps. During reach, extend shoulder and elbow before final wrist/hand placement; during push/pull, keep the hand attached to the prop while shoulder and elbow continue the force motion; during release, withdraw the hand and relax the arm progressively.  Preserve natural elbow bend and avoid straight-line locked arms unless the action requires it. Coordinate the whole body axis as one connected balance chain: ROOT and PELVIS establish travel and center-of-mass shift; SPINE and CHEST lean/rotate to support the action; NECK and HEAD follow that motion with a small delayed response while keeping the gaze aimed at the relevant subject or travel direction. SUPPORT-AND-WEIGHT RULE: At every keyframe, identify the actual supporting foot(s), hand(s), or prop contact before posing the torso. Keep the pelvis/center of mass vertically over the support area; during a single-leg stance, shift pelvis toward the planted foot before the opposite leg lifts. During landing, bend the supporting knee and lower the pelvis to absorb impact, then extend gradually. During lifting/carrying, bend hips and knees toward the load, keep the load close to the torso, and lean the chest slightly backward only as needed to counterbalance its weight; do not let the head lead the center of mass. During pushing, plant both feet (or the narrated support foot), move pelvis and chest toward the push direction, bend the rear leg and extend the front leg progressively; during pulling, shift pelvis backward toward the support foot and let the chest counter-lean without breaking the arm chain. For climbing, keep the pelvis between the current support foot/hand and the next foothold/handhold, transfer weight onto the new support before releasing the old one. For every transfer, show preparation, load acceptance, and recovery in ordered keyframes; never let the pelvis pass outside the support area without a visible recovery step or handhold. Head and neck follow the torso with a small delay and stable gaze; they must not be used to fake body balance. During walking, running, climbing, lifting, pushing, or landing, shift the torso over the supporting foot or contact point before transferring weight; do not let the chest, neck, or head float independently of the pelvis. Use subtle counter-rotation in the chest/neck/head to stabilize the gaze, with smaller head motion than torso motion. For starts, stops, turns, impacts, and recoveries, stagger pelvis, chest, neck, and head keyframes slightly so momentum reads naturally, but keep all joints connected and avoid exaggerated bobbing. For stationary actions, retain a stable base and move only the body segments needed by the narrated action. For every hand-object interaction, place contact targetPoint at the actual hand-to-object meeting point in normalized scene coordinates, and use the same meeting point for the hand and prop contact at that timestamp. Emit a chronological sequence when the action changes: TOUCH on first contact, HOLD while gripping, PUSH/PULL with progressively changing targetPoint values that move the prop in the intended direction, and RELEASE when the hand lets go. Do not represent a push or pull as a single stationary contact point; include multiple time-separated contact events and matching hand/prop motion keyframes throughout the action. CONTACT-ANCHOR RULE: For each interactive prop, set its layer pivot to the exact grip/contact anchor on the prop (handle, rim, edge, or surface point actually touched), not the prop's visual center. Draw/place the prop geometry around that pivot so the pivot visually lands on the contact point. The contact targetPoint is the same scene-space location for both the hand joint and that prop pivot at each contact timestamp. During HOLD, keep the hand attached to the chosen handle/anchor and keep the prop's anchor attached to the hand. During PUSH/PULL, move the hand and prop anchor together along a continuous path; successive contact targetPoints must describe a smooth trajectory, not widely spaced jumps. If the hand changes grip point, emit RELEASE from the old anchor, move/reach to the new point, then TOUCH/HOLD there. Never align the prop center to the hand unless the center itself is the actual contact point. STEP_ON is only for LEFT_FOOT or RIGHT_FOOT contacting a step/platform; never use STEP_ON for hands. Keep the hand pose closed around held objects and open/withdraw after RELEASE. Use layerTracks for every environment plane or prop that visibly moves: wind-swaying foliage, flowing water, drifting clouds, moving vehicles, falling objects, doors, tools, and action props. Each layerTracks entry must contain assetId and at least 3 ordered keyframes with normalized position, rotationDegrees, and optional scaleX/scaleY. Animate background depth planes subtly and independently for parallax; do not leave every environment layer static when the narration describes motion. Keep static layers out of layerTracks. Contact motion is applied on top of the prop's own layer motion. Never substitute walking or idle motion for the narrated action.
Every scene MUST declare all 22 listed joints, but emit actionTracks only for ROOT, each visible character layer, and any additional joint that actually moves. Each emitted track needs at least 3 keyframes. The app creates neutral tracks for hidden or non-moving joints, so do NOT emit redundant tracks for them. The anatomical parent hierarchy is mandatory and exact: ROOT=null; PELVIS=ROOT; SPINE=PELVIS; CHEST=SPINE; NECK=CHEST; HEAD=NECK; LEFT_SHOULDER=CHEST; LEFT_ELBOW=LEFT_SHOULDER; LEFT_WRIST=LEFT_ELBOW; LEFT_HAND=LEFT_WRIST; RIGHT_SHOULDER=CHEST; RIGHT_ELBOW=RIGHT_SHOULDER; RIGHT_WRIST=RIGHT_ELBOW; RIGHT_HAND=RIGHT_WRIST; LEFT_HIP=PELVIS; LEFT_KNEE=LEFT_HIP; LEFT_ANKLE=LEFT_KNEE; LEFT_FOOT=LEFT_ANKLE; RIGHT_HIP=PELVIS; RIGHT_KNEE=RIGHT_HIP; RIGHT_ANKLE=RIGHT_KNEE; RIGHT_FOOT=RIGHT_ANKLE. Never set a non-root parent to null and never detach a child joint. Keyframe positions for non-root joints are local motion offsets relative to their rest pose and parent; the renderer applies parent transforms root-to-leaf. ROOT position is the global character placement. Contact targetPoint is the scene-space point where the hand and prop must meet. Use only JointName enum values listed above. Contact types: TOUCH,HOLD,PUSH,PULL,RELEASE,STEP_ON. All normalized x/y coordinates must be between 0 and 1. Keyframe times must be within each scene duration. Include a camera track with at least two keyframes. Include narration cue matching exact supplied narration.
Each scene needs non-empty characterLayers, environmentLayers, and actionTracks. Props may be empty only if no prop is involved. Do not reuse generic character or environment SVG across unrelated scenes; maintain continuity by redrawing consistent assets.
Keep output compact but drawable. Never omit a required layer or invent an action. The narration, physicalAction, SVG composition, contacts, and joint tracks must depict the same exact event. NARRATION-TO-MOTION TIMING LOCK: First split the supplied narration into its actual ordered action beats (for example: approaches → reaches → picks up → carries → puts down); do not add, remove, or reorder events. Assign each beat a realistic time interval inside this scene, proportional to how much narration it occupies. Emit narrationCues as multiple chronological cues when the narration contains multiple distinct beats; each cue text must be an exact verbatim substring of the supplied narration, with no paraphrased or invented words. For every cue, relatedActionTrackIds must include all character joint tracks that visibly perform that beat, and only those relevant tracks. Put action-start, action-peak/contact, and action-completion keyframes inside the cue's own time interval; do not perform an action before its narrated beat begins or leave the character in an unrelated idle pose while that beat is spoken. Stagger connected joints naturally within the same beat: pelvis/torso preparation first, shoulder/hip drive next, elbow/knee follow-through next, wrist/hand/ankle/foot finish at the actual contact or placement moment. For a sequence of verbs, visibly complete the first action before transitioning to the next; preserve causal order and brief believable transitions. Keep the final pose consistent with the final narrated state. If the narration describes no movement, use a stable pose rather than inventing motion. The exact narration, cue intervals, joint tracks, object contacts, prop motion, and camera framing must all describe the same moment at every timestamp.
ACTION-CRITICAL VISIBILITY: Every prop referenced by an object contact MUST have visible=true and remain visually unobstructed for the entire contact interval; never hide it behind the character, scenery, or another prop. The contacting LEFT_HAND/RIGHT_HAND or LEFT_FOOT/RIGHT_FOOT layer must also be visible at the exact contact time. Place the prop's SVG pivot on its actual handle/grip/step-on anchor so the renderer can attach that anchor to targetPoint. At each TOUCH/HOLD/PUSH/PULL/RELEASE/STEP_ON event, include a camera keyframe at or immediately around that event time; aim the camera center at the weighted midpoint between the character's active contact point and the complete prop, while keeping the full interacting limb and prop inside a comfortable inner frame area (roughly 8% inset). Do not frame only the contact dot while cropping the hand, foot, prop, head, or support. For locomotion and climbing, preserve full-body and next-support visibility; if the action footprint is large, choose a wider composition rather than cropping. Keep the character and prop readable against the background with clear silhouette separation and no foreground occlusion.
CAMERA AND COMPOSITION LOCK: Compose each scene around the complete narrated action, not just the character's torso. Keep the full stick figure visible from head through both feet whenever locomotion, climbing, landing, or a weight transfer is shown. Keep every action-critical prop, its active grip/contact point, and the supporting foothold/handhold visible together with the interacting hand/foot. Leave a safe margin of at least 8% of the frame around moving subjects and critical props; do not place hands, feet, heads, or contact points against the frame edge. Choose shot scale from the action: wide shot for travel, multiple characters, climbing routes, or large props; medium shot for a single full-body action; close framing only for a stationary detail when no required limb, support, or prop is cropped. Track the action with restrained center movement that anticipates the next narrated beat slightly, then eases to follow; never whip-pan, oscillate, or zoom in/out repeatedly. Keep zoom conservative (normally 0.85–1.15) and change it only when the story's distance or action clarity requires it. When a character walks or carries an object across the scene, pan smoothly to keep both in frame without changing their screen direction. For a hand-object action, frame the character's upper body, the contacting hand, and the entire prop simultaneously; for climbing, include the next foothold/handhold and current support. Keep the horizon and scene orientation stable unless narration explicitly calls for a camera rotation. Camera motion must reveal the action, never hide missing character/prop movement or create apparent motion in place of joint animation. Use at least three time-ordered camera keyframes for a moving shot (start, action peak, settle); use two for a truly static shot, with gentle center/zoom changes and no sudden jumps.
""".trimIndent()
        val effectivePrompt = if (compactOutput) systemPrompt + "\n\nCOMPACT MODE (MANDATORY): Return the same complete JSON schema, but aggressively minimize output size. STICK-FIGURE STYLE OVERRIDES ALL OTHER ART DIRECTION: every character is a minimalist 2D stick figure made from a simple round/oval head, clean rounded line-like torso and limb segments, tiny readable hands/feet, and only a few flat colors; never draw realistic anatomy, detailed cartoon bodies, muscles, skin texture, or elaborate clothing. Keep the same simple silhouette and identity cues across all scenes while retaining separate joint layers for animation. LIMB LOCK: use thin rounded line/capsule arms and legs with consistent thickness and segment lengths; small overlapping joints, tiny mitten-like hands (no detailed fingers except essential grips), and small consistent rounded feet/shoes. Keep hands on exact prop contact points. PROP ANCHOR: set each interactive prop layer pivot at its actual handle/grip point, not its center; draw its SVG around that pivot. At every TOUCH/HOLD/PUSH/PULL timestamp, the prop pivot and hand targetPoint must be the same scene-space point. During PUSH/PULL, advance both together through smooth, closely spaced targetPoints; never snap or align the prop center unless that is the real touch point. For a changed grip, RELEASE, reach, then TOUCH/HOLD the new anchor. WALK CYCLE LOCK: alternate one planted stance foot and one lifted swing foot. While ROOT travels, counter-offset the stance foot/ankle local translation by ROOT displacement so the planted sole stays fixed at the same scene-space ground point until toe-off. Swing leg must show clear knee flexion and foot lift, then knee extension and bent-knee landing; keep the sole level in mid-stance, lift the heel at toe-off, angle the toe naturally during swing, and settle the sole flat at touchdown. Coordinate ankle motion with knee flexion and avoid sudden foot-angle flips. Include touchdown, mid-stance, toe-off, mid-swing and next-touchdown keyframes before swapping legs. Never skate the stance foot, stretch limb lengths, or move both feet together. Use one shared timeline: when one foot is lifted in SWING, the opposite foot must remain planted in STANCE or complete its landing first. Make left/right vertical lift curves phase-opposed; never overlap both feet's airborne intervals in ordinary walking. Transfer support only after touchdown, then start the opposite toe-off. ARM COUNTER-SWING LOCK: on the shared walking timeline, swing each free arm opposite its same-side leg (left leg forward = right arm forward); shoulder initiates, elbow stays slightly bent, wrist/hand follow with a small delay. Give shoulder/elbow/wrist/hand at least five ordered gait samples, small restrained arcs, fixed segment scale/length, and no crossing or exaggerated pumping. Suppress swing on any arm holding, carrying, pushing, pulling, climbing, supporting, or making a narrated gesture; contact always wins, and only the free arm may swing. No arm swing in stationary scenes. Arms counter-swing subtly. Climbing must show a reaching foot, supporting foot, and purposeful handholds. Never show disconnected floating limbs or root-only fake walking. NARRATION SYNC: split narration into ordered verb/action beats without inventing events; create chronological narration cues whose text is exact verbatim narration substrings. Put each beat's start, peak/contact, and completion keyframes inside its cue interval. Coordinate pelvis/torso preparation, shoulder/hip drive, elbow/knee follow-through, and hand/foot contact in that order. Complete each narrated action before starting the next; never show the next action early or unrelated idle motion during narration. The last pose must match the final narrated state. Declare all 22 joints. Include ROOT and tracks only for visible character layers and joints that move; each emitted track needs at least 3 compact keyframes and the exact anatomical parent. The app fills neutral tracks for hidden, non-moving ancestor joints. Do not omit tracks for visible layers or hands. Always include distinct HEAD, CHEST, LEFT_WRIST, LEFT_HAND, RIGHT_WRIST, RIGHT_HAND, LEFT_FOOT, and RIGHT_FOOT character layers, plus any additional visible joints needed for the action. Never combine or omit either hand. Include a matching track for every emitted character layer. All contacts must match an emitted hand/joint layer and its track. Use at most 3 environment layers and 3 prop layers. Every SVG must be a compact, complete SVG document under 1200 characters, using a few simple path/circle/rect elements and the same 720x1280 viewBox. CHARACTER LOCK: reproduce the same face, hair, outfit, footwear, accessories, and exact base SVG fill colors in every scene; preserve head-to-body, shoulder-to-head, torso-to-head, upper-arm-to-forearm, and thigh-to-shin ratios; never change body build or segment lengths; vary only pose/action/expression, never redesign the character. Even in compact SVGs, preserve joint coverage: extend adjoining segment geometry 12-16 scene pixels beneath the neighboring part, use matching filled joint caps, and never leave edge-to-edge endpoints or background gaps at the maximum bend. No decorative detail, whitespace, comments, or redundant attributes. Keep all required action tracks, layerTracks, contacts, camera keyframes, and narration cues. For walking/running, alternate planted and swinging feet with visible lift and stable stance-foot position relative to ROOT; never fake walking with root translation alone. Coordinate ROOT/PELVIS/SPINE/CHEST/NECK/HEAD as one balance chain: shift the torso over the supporting foot/contact point, let the chest lead or recover with the action, and let the head follow slightly later while keeping gaze on the subject or travel direction. For walking/running, explicitly emit synchronized ROOT, PELVIS, SPINE and CHEST tracks with at least five gait-phase samples covering left stance, both support transfers, right stance and recovery. Shift PELVIS toward the planted foot before the opposite foot lifts; lower it slightly at touchdown with the bent knee, then recover smoothly after the new foot accepts weight. Keep shifts subtle and continuous, with no lateral snap or unsupported drift. SUPPORT-WEIGHT LOCK: identify the actual supporting foot/hand at every pose; shift pelvis over that support before lifting the opposite foot or releasing a grip. Landings absorb impact with a bent support knee and lowered pelvis. Lifting/carrying keeps the load close and uses a small torso counter-lean; pushing plants the feet and moves pelvis/chest into the force; pulling shifts pelvis back toward the support. Climbing transfers weight onto the new foothold/handhold before releasing the old one. Show preparation, load acceptance, and recovery keyframes; no unsupported center-of-mass drift or floating torso. Keep head motion smaller than torso motion, use subtle counter-rotation for gaze stability, and never let the upper body float independently. CAMERA AND COMPOSITION LOCK: Compose each scene around the complete narrated action, not just the character's torso. Keep the full stick figure visible from head through both feet whenever locomotion, climbing, landing, or a weight transfer is shown. Keep every action-critical prop, its active grip/contact point, and the supporting foothold/handhold visible together with the interacting hand/foot. Leave a safe margin of at least 8% of the frame around moving subjects and critical props; do not place hands, feet, heads, or contact points against the frame edge. Choose shot scale from the action: wide shot for travel, multiple characters, climbing routes, or large props; medium shot for a single full-body action; close framing only for a stationary detail when no required limb, support, or prop is cropped. Track the action with restrained center movement that anticipates the next narrated beat slightly, then eases to follow; never whip-pan, oscillate, or zoom in/out repeatedly. Keep zoom conservative (normally 0.85–1.15) and change it only when the story's distance or action clarity requires it. When a character walks or carries an object across the scene, pan smoothly to keep both in frame without changing their screen direction. For a hand-object action, frame the character's upper body, the contacting hand, and the entire prop simultaneously; for climbing, include the next foothold/handhold and current support. Keep the horizon and scene orientation stable unless narration explicitly calls for a camera rotation. Camera motion must reveal the action, never hide missing character/prop movement or create apparent motion in place of joint animation. Use at least three time-ordered camera keyframes for a moving shot (start, action peak, settle); use two for a truly static shot, with gentle center/zoom changes and no sudden jumps. For compact mode, still obey all ACTION-CRITICAL VISIBILITY and CAMERA AND COMPOSITION LOCK requirements; never hide contact props or contacting limbs to save tokens. Never abbreviate keys or omit SVG closing tags. Output one complete JSON object only." else systemPrompt
        val body = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", effectivePrompt))))
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", "Create the complete story-specific 2D vector animation design for these chronological scenes. Return one JSON object only.\n" + sceneInput)))))
            put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", if (compactOutput) 0.2 else 0.25).put("maxOutputTokens", if (compactOutput) 32768 else 65536))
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
            val jsonStart = unfenced.indexOf('{')
            val jsonEnd = unfenced.lastIndexOf('}')
            if (jsonStart < 0 || jsonEnd <= jsonStart) {
                throw IOException("Gemini visual-design response did not contain a JSON object. Please retry.")
            }
            val raw = unfenced.substring(jsonStart, jsonEnd + 1)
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
                throw IOException(
                    "Gemini visual-design response could not be parsed as JSON.$hint finishReason=${finishReason.ifBlank { "UNKNOWN" }}, responseChars=$responseChars, start=$preview, end=$tail",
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
        for (attempt in 0..3) {
            val response = try {
                client.newCall(request).execute()
            } catch (error: java.net.UnknownHostException) {
                throw IOException("Internet connection is required to prepare 2D animation assets.", error)
            } catch (error: java.net.SocketTimeoutException) {
                if (attempt == 3) throw IOException("2D visual design generation timed out after 4 attempts. Please retry.", error)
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

            if (retryable && attempt < 3) {
                val retryAfterMs = response.header("Retry-After")?.toLongOrNull()?.times(1_000L)
                val waitMs = (retryAfterMs ?: (1_500L * (1L shl attempt))).coerceIn(1_000L, 20_000L)
                response.close()
                delay(waitMs)
                continue
            }
            if (response.code == 503) {
                response.close()
                throw IOException("Gemini is under high demand. Automatic retries were attempted; please wait briefly and try again. $message")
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

    private fun normalizeGeminiJson(source: String): String {
        val input = source.removePrefix("\uFEFF")
        val output = StringBuilder(input.length)
        var inString = false
        var escaped = false
        var index = 0
        while (index < input.length) {
            val char = input[index]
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
                if (char == '"') {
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
