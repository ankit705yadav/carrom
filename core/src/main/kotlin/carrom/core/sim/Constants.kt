package carrom.core.sim

// Lengths are centimetres, times are seconds, masses are relative to one coin.
// The board is centred on the origin. White shoots from the baseline at
// negative y, black from the one at positive y.

/** Half the side of the 74 cm playing surface. */
const val HALF_BOARD = 37.0

const val COIN_RADIUS = 1.59
const val STRIKER_RADIUS = 2.065
const val COIN_MASS = 1.0
const val STRIKER_MASS = 3.0

/** Pockets sit in the corners, touching both cushions. */
const val POCKET_RADIUS = 2.25
const val POCKET_CENTRE = HALF_BOARD - POCKET_RADIUS

/** Distance of each baseline's centre line from the middle of the board. */
const val BASELINE_Y = 25.26

/** The striker's centre may sit this far either side of the baseline's middle. */
const val BASELINE_HALF_LENGTH = 21.9

const val WHITE = 0
const val BLACK = 1
const val NOBODY = -1

// Body indices. Coins 0..8 are white, 9..17 black, 18 is the queen and 19 the
// striker. Every loop over bodies runs in this order.
const val COINS_PER_SIDE = 9
const val QUEEN = 18
const val COIN_COUNT = 19
const val STRIKER = 19
const val BODY_COUNT = 20

/** Fixed simulation rate. Small steps keep fast coins from skipping contacts. */
const val STEPS_PER_SECOND = 2400
const val DT = 1.0 / STEPS_PER_SECOND

/**
 * Raise this whenever a change here or in [World] makes the same shot land
 * differently. Two devices on different versions would disagree about every
 * shot, so they refuse to play each other.
 */
const val SIM_VERSION = 3

/**
 * How a moving body slows: by [FRICTION] cm/s² however fast it is going, plus
 * [DRAG] times its speed. The second part bites hardest on a fresh shot and
 * fades as the body slows, so things leave briskly and then drift to a stop.
 */
const val FRICTION = 22.0
const val DRAG = 0.55
const val COIN_RESTITUTION = 0.85

/** How much of its speed into a cushion a body keeps coming back out. */
const val CUSHION_RESTITUTION = 0.93

/** Grip between a body's rim and the cushion, which slows it along the rail as it bounces. */
const val CUSHION_FRICTION = 0.09

/**
 * The most of its speed along the rail that a bounce can take from a body.
 * Past a third, a disc is no longer skidding against the cushion but rolling
 * along it, and the cushion has no more grip to give.
 */
const val CUSHION_ROLL = 1.0 / 3.0

const val MIN_SHOT_SPEED = 20.0
const val MAX_SHOT_SPEED = 170.0

/** A shot is forced to rest after this long, as a guard against endless loops. */
const val MAX_SHOT_STEPS = STEPS_PER_SECOND * 30

/** Which player a coin belongs to, or [NOBODY] for the queen and striker. */
fun ownerOf(body: Int): Int = when {
    body < COINS_PER_SIDE -> WHITE
    body < QUEEN -> BLACK
    else -> NOBODY
}

fun opponentOf(player: Int): Int = 1 - player

fun baselineY(player: Int): Double = if (player == WHITE) -BASELINE_Y else BASELINE_Y

fun radiusOf(body: Int): Double = if (body == STRIKER) STRIKER_RADIUS else COIN_RADIUS
