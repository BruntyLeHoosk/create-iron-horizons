package cz.brunty.railgen.plan;

/** Where a route's centre line may run. */
@FunctionalInterface
public interface Region {
	boolean allows(double x, double z);
}
