package aeonics.data;

import aeonics.util.Json;

/**
 * Bounds the nesting of maps and lists walked by the data structures, so that a structure containing itself fails
 * with an ordinary exception instead of overflowing the stack
 */
final class Nesting
{
	private Nesting() { /* no instances */ }
	
	private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
	
	/**
	 * Enters one more level of nesting for the current thread. The caller leaves it with <code>depth[0]--</code>
	 * in a finally block.
	 * @return the depth counter of the current thread
	 * @throws IllegalStateException if the nesting is deeper than {@link Json#MAX_DEPTH} levels, which is the case
	 * of a structure containing itself
	 */
	static int[] enter()
	{
		int[] depth = DEPTH.get();
		if( depth[0] >= Json.MAX_DEPTH )
			throw new IllegalStateException("Data nested deeper than " + Json.MAX_DEPTH + " levels, or containing itself");
		depth[0]++;
		return depth;
	}
}
