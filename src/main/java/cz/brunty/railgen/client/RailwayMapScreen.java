package cz.brunty.railgen.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

import cz.brunty.railgen.command.Chat;
import cz.brunty.railgen.network.MapRequest;
import cz.brunty.railgen.network.MapRoute;
import cz.brunty.railgen.network.MapService;
import cz.brunty.railgen.network.MapStations.Station;
import cz.brunty.railgen.network.MapTrains;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.query.NetworkQueries;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * The railway map: the planned network around the player, to pan and zoom, with every station's details, the lines
 * between them and journeys planned across the network. Everything shown comes from the server's plan, so it shows
 * track that is not generated yet as well. Under it lies a sketch of the land the player has seen, and on it run the
 * trains, which can be followed.
 */
public final class RailwayMapScreen extends Screen {

	private static final int BAR = 26;
	private static final int STATUS = 14;
	private static final int PANEL = 188;
	private static final int ROW = 12;
	private static final int BUTTON = 18;
	/** The panel's buttons with a short label, [TP] and [XYZ]. */
	private static final int SMALL_BUTTON = 28;
	/** Pixels per block at the farthest and the closest zoom. */
	private static final double MIN_SCALE = 1 / 14.0;
	private static final double MAX_SCALE = 2.5;
	/** At least this zoom when the map shows a station that was looked for. */
	private static final double FOUND_SCALE = 0.12;
	/** The farthest zoom also keeps the view within this many of the largest squares the server is asked for across. */
	private static final int MAX_SQUARES_ACROSS = 3;
	private static final int MAX_MATCHES = 7;
	/** How far beside the map, in pixels, a station can be for its label to reach onto it. */
	private static final int LABEL_REACH = 160;
	/** How long the server is given to find a station on the whole network before the map says it is not there. */
	private static final long SEARCH_WAIT_MS = 5000;
	/** Round lengths the scale bar shows, in blocks; one of them is always between 40 and 100 pixels long. */
	private static final int[] SCALE_LENGTHS = { 10, 25, 50, 100, 250, 500, 1000, 2000, 5000, 10000 };
	/** Points of a line closer on screen than this, in pixels, are drawn as one. */
	private static final float MIN_SEGMENT = 1.5f;

	static final int BG = 0xFF0D1117;
	static final int GRID = 0xFF151B23;
	static final int GRID_CELL = 0xFF212A35;
	static final int BAR_BG = 0xF5161B22;
	static final int LINE = 0xFF30363D;
	static final int PANEL_BG = 0xF50F141A;
	static final int TEXT = 0xFFE6EDF3;
	static final int MUTED = 0xFF8B949E;
	/** The dimmest text, still readable on the background. */
	static final int FAINT = 0xFF7D8590;
	/** Thin lines that only guide the eye. */
	static final int RULE = 0xFF545D68;
	static final int ACCENT = 0xFFF2CC60;
	static final int CASING = 0xFF030507;
	static final int TRACK = 0xFFC9D1D9;
	static final int BRIDGE = 0xFF79C0FF;
	/** The band under a tunnel's dashes, which are in the track's colour. */
	static final int TUNNEL = 0xFF3D444D;
	static final int PENDING = 0x99F2CC60;
	static final int PLATE = 0xC80D1117;
	static final int WHITE = 0xFFFFFFFF;

	/** What the map was left showing, to open it the same way again in this game. */
	private record Remembered(double scale, boolean legend, Station selected, Station journeyFrom, Station journeyTo) {}

	private static Remembered remembered;

	private double viewX;
	private double viewZ;
	private double scale = -1;
	/** A station to pick once it arrives, when the map was opened for one: its name and its cell. */
	private String pendingSelect;
	private int pendingCellX;
	private int pendingCellZ;
	/** A station's name the server is looking for on the whole network, and until when the map waits for it. */
	private String searching;
	private long searchingUntil;

	private Station selected;
	private Station hovered;
	private MapRoute hoveredRoute;
	private MapTrains.Train hoveredTrain;
	/** The train the map moves with, or null. */
	private UUID followed;
	private Station journeyFrom;
	private ClientMapData.Journey journey;
	private boolean legend;

	private EditBox search;
	private List<Station> matches = List.of();
	private final List<AbstractWidget> panelWidgets = new ArrayList<>();
	private final List<Link> links = new ArrayList<>();

	private boolean pressed;
	private boolean dragged;
	private double pressX;
	private double pressY;
	private long lastClick;
	private Station lastClicked;
	private Component message;
	private long messageUntil;
	private int seenVersion = -1;
	/** Set by a key the map acted on, so the character the key also types does not land in the search box. */
	private boolean swallowNextChar;
	/** What the hover over stations and lines was last worked out for; it is worked out again only when that changes. */
	private HoverInput hoverInput;
	private Station stationUnderMouse;
	private MapRoute routeUnderMouse;

	private record HoverInput(int mouseX, int mouseY, double viewX, double viewZ, double scale, int right, int version) {}

	/** A clickable station name in the side panel. */
	private record Link(int x0, int y0, int x1, int y1, Station station) {
		boolean contains(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

	RailwayMapScreen(double x, double z, String select) {
		super(Component.translatable("railgen.map.title"));
		this.viewX = x;
		this.viewZ = z;
		if (remembered != null) {
			scale = remembered.scale();
			legend = remembered.legend();
			if (select == null)
				selected = remembered.selected();
			if (remembered.journeyFrom() != null)
				journey = ClientMapData.journey(remembered.journeyFrom(), remembered.journeyTo());
		}
		awaitSelect(x, z, select);
	}

	/** Forgets how the map was left, for the next game. */
	static void forget() {
		remembered = null;
	}

	@Override
	public void removed() {
		remembered = new Remembered(scale, legend, selected, journey == null ? null : journey.stops().getFirst(),
			journey == null ? null : journey.stops().getLast());
	}

	/** Picks the station called {@code name} at (x, z) once it is known; none if {@code name} is null. */
	private void awaitSelect(double x, double z, String name) {
		pendingSelect = name;
		pendingCellX = NetworkPlan.cellOf((int) Math.floor(x));
		pendingCellZ = NetworkPlan.cellOf((int) Math.floor(z));
	}

	/** Moves the open map to (x, z) for the station called {@code select} there, which it picks once it is known. */
	void jumpTo(double x, double z, String select) {
		followed = null;
		searching = null;
		viewX = x;
		viewZ = z;
		if (select != null && scale < FOUND_SCALE)
			scale = FOUND_SCALE;
		awaitSelect(x, z, select);
		seenVersion = -1;
	}

	/** The map centred where the player stands, or would come out in the overworld. */
	static RailwayMapScreen atPlayer() {
		Player player = Minecraft.getInstance().player;
		double s = player.level().dimensionType().coordinateScale();
		return new RailwayMapScreen(player.getX() * s, player.getZ() * s, null);
	}

	@Override
	public boolean isPauseScreen() {
		// the server keeps planning while the map is open, also in single player
		return false;
	}

	// ---- layout ----------------------------------------------------------------------------------------------------

	@Override
	protected void init() {
		scale = clampScale(scale < 0 ? Math.min(width, height - BAR - STATUS) / (double) MapConfig.ZOOM.get() : scale);
		int right = width - 8;
		int buttonW = 54;
		Button legendButton = Button.builder(Component.translatable("railgen.map.legend"), b -> legend = !legend)
			.bounds(right - buttonW, 4, buttonW, 18).tooltip(Tooltip.create(Component.translatable("railgen.map.legend.tooltip")))
			.build();
		Button meButton = Button.builder(Component.translatable("railgen.map.me"), b -> centreOnPlayer())
			.bounds(right - 2 * buttonW - 4, 4, buttonW, 18).tooltip(Tooltip.create(Component.translatable("railgen.map.me.tooltip")))
			.build();
		Button terrainButton = Button.builder(Component.translatable("railgen.map.terrain"), b -> toggleTerrain())
			.bounds(right - 3 * buttonW - 8, 4, buttonW, 18)
			.tooltip(Tooltip.create(Component.translatable("railgen.map.terrain.tooltip"))).build();
		int searchW = Mth.clamp(width - 3 * buttonW - 240, 80, 170);
		String query = search == null ? "" : search.getValue();
		search = new EditBox(font, right - 3 * buttonW - 14 - searchW, 5, searchW, 16,
			Component.translatable("railgen.map.search"));
		search.setMaxLength(48);
		search.setHint(Component.translatable("railgen.map.search_hint").withColor(FAINT & 0xFFFFFF));
		search.setValue(query);
		search.setResponder(q -> updateMatches());
		addRenderableWidget(search);
		addRenderableWidget(terrainButton);
		addRenderableWidget(meButton);
		addRenderableWidget(legendButton);
		panelWidgets.clear();
		rebuildPanel();
		requestData();
	}

	private void rebuildPanel() {
		for (AbstractWidget w : panelWidgets)
			removeWidget(w);
		panelWidgets.clear();
		if (selected == null)
			return;
		Station station = selected;
		// one row, so that all four lines fit above it on the smallest screen: the short buttons the chat has too,
		// then the journey
		List<Button> buttons = new ArrayList<>();
		if (minecraft.player != null && minecraft.player.hasPermissions(2))
			buttons.add(Button.builder(Component.translatable("railgen.button.tp"), b -> {
				minecraft.player.connection.sendCommand(Chat.command("tp", station.x(), station.z(), station.name()));
				onClose();
			}).tooltip(Tooltip.create(Component.translatable("railgen.hover.tp"))).build());
		buttons.add(Button.builder(Component.translatable("railgen.button.copy"), b -> {
			double[] p = NetworkQueries.platform(station.x(), station.y(), station.z(), station.kind());
			minecraft.keyboardHandler.setClipboard((int) Math.floor(p[0]) + " " + (int) p[1] + " " + (int) Math.floor(p[2]));
			flash(Component.translatable("railgen.map.copied"));
		}).tooltip(Tooltip.create(Component.translatable("railgen.hover.copy"))).build());
		if (journey != null && journey.stops(station))
			buttons.add(Button.builder(Component.translatable("railgen.map.button.clear_journey"), b -> {
				journey = null;
				rebuildPanel();
			}).build());
		else if (journeyFrom == null)
			buttons.add(Button.builder(Component.translatable("railgen.map.button.journey_from"), b -> {
				journeyFrom = station;
				journey = null;
				rebuildPanel();
			}).tooltip(Tooltip.create(Component.translatable("railgen.map.pick_destination"))).build());
		else if (journeyFrom.equals(station))
			buttons.add(Button.builder(Component.translatable("railgen.map.button.cancel"), b -> {
				journeyFrom = null;
				rebuildPanel();
			}).build());
		else
			buttons.add(Button.builder(Component.translatable("railgen.map.button.journey_to"), b -> {
				planJourney(journeyFrom, station);
				journeyFrom = null;
				rebuildPanel();
			}).build());
		int x = width - PANEL + 10;
		for (Button b : buttons) {
			boolean last = b == buttons.getLast();
			b.setRectangle(last ? width - 10 - x : SMALL_BUTTON, BUTTON, x, panelButtonsY());
			x += SMALL_BUTTON + 4;
			panelWidgets.add(addRenderableWidget(b));
		}
	}

	/** The top of the panel's row of buttons. */
	private int panelButtonsY() {
		return height - STATUS - 8 - BUTTON;
	}

	private int mapRight() {
		return selected != null ? width - PANEL : width;
	}

	private int mapBottom() {
		return height - STATUS;
	}

	private double centreX() {
		return mapRight() / 2.0;
	}

	private double centreY() {
		return (BAR + mapBottom()) / 2.0;
	}

	private float sx(double x) {
		return (float) (centreX() + (x - viewX) * scale);
	}

	private float sy(double z) {
		return (float) (centreY() + (z - viewZ) * scale);
	}

	private double wx(double px) {
		return viewX + (px - centreX()) / scale;
	}

	private double wz(double py) {
		return viewZ + (py - centreY()) / scale;
	}

	private boolean inMap(double x, double y) {
		return x >= 0 && x < mapRight() && y >= BAR && y < mapBottom();
	}

	private double clampScale(double s) {
		return Mth.clamp(s, minScale(), MAX_SCALE);
	}

	/** The farthest zoom: no farther than the server is asked for in one go on a large screen either. */
	private double minScale() {
		int cells = MAX_SQUARES_ACROSS * (2 * MapRequest.MAX_RADIUS + 1);
		return Math.max(MIN_SCALE, Math.max(mapRight(), mapBottom() - BAR) / (double) (cells * NetworkPlan.CELL));
	}

	// ---- data ------------------------------------------------------------------------------------------------------

	@Override
	public void tick() {
		requestData();
		ClientTrainData.request();
		if (seenVersion != ClientMapData.version()) {
			seenVersion = ClientMapData.version();
			// the station of that name in that cell: names repeat across the world
			Station s = pendingSelect == null ? null : ClientMapData.station(pendingCellX, pendingCellZ);
			if (s != null && s.name().equalsIgnoreCase(pendingSelect)) {
				pendingSelect = null;
				select(s, true);
			}
			updateMatches();
		}
		if (searching != null && Util.getMillis() > searchingUntil) {
			flash(Component.translatable("railgen.map.not_found", searching));
			searching = null;
		}
	}

	/**
	 * Asks for the cells the view covers, as far as the server lets the map look from the player: in squares of cells,
	 * the middle one first, and a square only once those before it are asked for.
	 */
	private void requestData() {
		int x0 = NetworkPlan.cellOf((int) Math.floor(wx(0)));
		int x1 = NetworkPlan.cellOf((int) Math.floor(wx(mapRight())));
		int z0 = NetworkPlan.cellOf((int) Math.floor(wz(BAR)));
		int z1 = NetworkPlan.cellOf((int) Math.floor(wz(mapBottom())));
		for (int[] square : ClientMapData.squares(x0, z0, x1, z1))
			if (!tooFar(square[0], square[1]) && !ClientMapData.request(square[0], square[1], square[2]))
				return;
	}

	private boolean tooFar(int cellX, int cellZ) {
		Player p = minecraft.player;
		if (p == null)
			return true;
		double s = p.level().dimensionType().coordinateScale();
		int px = NetworkPlan.cellOf((int) Math.floor(p.getX() * s));
		int pz = NetworkPlan.cellOf((int) Math.floor(p.getZ() * s));
		return Math.max(Math.abs(cellX - px), Math.abs(cellZ - pz)) > MapService.MAX_CELLS_AWAY;
	}

	private void updateMatches() {
		if (search == null)
			return;
		String q = query().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			matches = List.of();
			return;
		}
		matches = ClientMapData.stations().stream().filter(s -> s.name().toLowerCase(Locale.ROOT).contains(q))
			.sorted(Comparator.<Station>comparingInt(s -> s.name().toLowerCase(Locale.ROOT).startsWith(q) ? 0 : 1)
				.thenComparingDouble(s -> Math.hypot(s.x() - viewX, s.z() - viewZ)))
			.limit(MAX_MATCHES).toList();
	}

	private String query() {
		return search.getValue().trim();
	}

	/**
	 * Has the server look for a station of that name around the player, beyond the stations the map has; it answers by
	 * moving this map there, or in chat that there is none.
	 */
	private void searchNetwork(String name) {
		closeSearch();
		searching = name;
		searchingUntil = Util.getMillis() + SEARCH_WAIT_MS;
		minecraft.player.connection.sendCommand("railgen map " + name);
	}

	private void planJourney(Station from, Station to) {
		journey = ClientMapData.journey(from, to);
		if (journey == null)
			flash(Component.translatable("railgen.map.no_journey", from.name(), to.name()));
	}

	private void toggleTerrain() {
		boolean shown = !MapConfig.SHOW_LAND.get();
		MapConfig.SHOW_LAND.set(shown);
		MapConfig.SHOW_LAND.save();
		flash(Component.translatable(shown ? "railgen.map.terrain.on" : "railgen.map.terrain.off"));
	}

	/** Keeps the followed train in the middle of the map; lets go of it once it is gone. */
	private void follow() {
		if (followed == null)
			return;
		MapTrains.Train train = ClientTrainData.find(followed);
		if (train == null) {
			followed = null;
			flash(Component.translatable("railgen.map.train.gone"));
			return;
		}
		float[] p = ClientTrainData.points(train, Util.getMillis());
		if (p.length >= 2) {
			viewX = p[0];
			viewZ = p[1];
		}
	}

	private void flash(Component text) {
		message = text;
		messageUntil = Util.getMillis() + 3500;
	}

	// ---- drawing ---------------------------------------------------------------------------------------------------

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		if (devMouse != null) {
			mouseX = (int) devMouse[0];
			mouseY = (int) devMouse[1];
		}
		follow();
		updateHover(mouseX, mouseY);
		super.render(g, mouseX, mouseY, partialTick);
		drawMatches(g, mouseX, mouseY);
		drawTooltip(g, mouseX, mouseY);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, width, height, BG);
		g.enableScissor(0, BAR, mapRight(), mapBottom());
		if (MapConfig.SHOW_LAND.get()) {
			g.flush();
			TerrainMap.draw(g, viewX, viewZ, scale, centreX(), centreY(), 0, BAR, mapRight(), mapBottom());
		}
		drawGrid(g);
		drawFootprints(g);
		drawRoutes(g);
		drawStations(g);
		drawTrains(g);
		drawPlayer(g);
		g.flush();
		drawLabels(g);
		drawScaleBar(g);
		g.flush();
		g.disableScissor();
		drawTopBar(g);
		drawStatusBar(g, mouseX, mouseY);
		if (selected != null)
			drawPanel(g, mouseX, mouseY);
		if (legend)
			drawLegend(g);
		g.flush();
	}

	private void drawGrid(GuiGraphics g) {
		double x0 = wx(0);
		double x1 = wx(mapRight());
		double z0 = wz(BAR);
		double z1 = wz(mapBottom());
		int step = scale * 256 >= 28 ? 256 : NetworkPlan.CELL;
		// over the land the grid only shows through
		boolean land = MapConfig.SHOW_LAND.get();
		int minor = land ? 0x14FFFFFF : GRID;
		int major = land ? 0x2AFFFFFF : GRID_CELL;
		for (long k = Math.floorDiv((long) Math.floor(x0), step); k * step <= x1; k++) {
			float px = sx(k * step);
			boolean cell = Math.floorMod(k * step, NetworkPlan.CELL) == 0;
			MapDraw.rect(g, px, BAR, px + 1, mapBottom(), cell ? major : minor);
		}
		for (long k = Math.floorDiv((long) Math.floor(z0), step); k * step <= z1; k++) {
			float py = sy(k * step);
			boolean cell = Math.floorMod(k * step, NetworkPlan.CELL) == 0;
			MapDraw.rect(g, 0, py, mapRight(), py + 1, cell ? major : minor);
		}
	}

	private void drawFootprints(GuiGraphics g) {
		if (scale < 0.16)
			return;
		for (Station s : ClientMapData.stations()) {
			Hub.Kind k = s.kind();
			float x0 = sx(s.x() - k.halfX());
			float x1 = sx(s.x() + k.halfX() + 1);
			float y0 = sy(s.z() - k.halfZ());
			float y1 = sy(s.z() + k.halfZ() + 1);
			if (x1 < 0 || x0 > mapRight() || y1 < BAR || y0 > mapBottom())
				continue;
			int c = kindColor(k) & 0xFFFFFF;
			MapDraw.rect(g, x0, y0, x1, y1, 0x16000000 | c);
			MapDraw.frame(g, x0, y0, x1, y1, 1, 0x40000000 | c);
		}
	}

	private float casingWidth() {
		return (float) Mth.clamp(3.4 + scale * 5, 4.2, 8);
	}

	/**
	 * The track inside each station, as world-coordinate polylines: the main line across the footprint to the east and
	 * west ports, and the branches that curve off it to the north and south ports where those lines exist, as
	 * {@code HubPlan} lays them out.
	 */
	private List<double[]> hubTracks() {
		List<double[]> tracks = new ArrayList<>();
		for (Station s : ClientMapData.stations()) {
			Hub.Kind k = s.kind();
			double x = s.x() + 0.5;
			double z = s.z() + 0.5;
			if (sx(x + k.halfX()) < -20 || sx(x - k.halfX()) > mapRight() + 20 || sy(z + k.halfZ()) < BAR - 20
				|| sy(z - k.halfZ()) > mapBottom() + 20)
				continue;
			tracks.add(new double[] { x - k.halfX() - 1, z, x + k.halfX() + 1, z });
			int b = k.branchOffset();
			int shift = Hub.BRANCH_SHIFT;
			if (hasLine(s, Dir.N))
				tracks.add(new double[] { x - b, z, x - b - 19, z - 8, x - b - shift, z - shift, x - b - shift,
					z - k.halfZ() - 1 });
			if (hasLine(s, Dir.S))
				tracks.add(new double[] { x + b, z, x + b + 19, z + 8, x + b + shift, z + shift, x + b + shift,
					z + k.halfZ() + 1 });
		}
		return tracks;
	}

	private static boolean hasLine(Station s, Dir side) {
		MapRoute r = ClientMapData.route(s.cellX(), s.cellZ(), side);
		return r != null && r.summary() != null;
	}

	private void drawPolyline(GuiGraphics g, double[] points, float width, int color) {
		for (int i = 0; i + 3 < points.length; i += 2) {
			float x1 = sx(points[i]);
			float y1 = sy(points[i + 1]);
			float x2 = sx(points[i + 2]);
			float y2 = sy(points[i + 3]);
			MapDraw.line(g, x1, y1, x2, y2, width, color);
			MapDraw.square(g, x2, y2, width / 2, color);
		}
	}

	private void drawRoutes(GuiGraphics g) {
		float casing = casingWidth();
		float core = Math.max(2.2f, casing - 2.4f);
		List<double[]> hubTracks = hubTracks();
		for (double[] track : hubTracks)
			drawPolyline(g, track, casing, CASING);
		for (double[] track : hubTracks)
			drawPolyline(g, track, core, TRACK);
		float phase = (Util.getMillis() / 45) % 6;
		// lines still being planned: a dotted line between the stations, moving
		for (long key : ClientMapData.pendingRoutes()) {
			long cell = Math.floorDiv(key, 2);
			boolean east = Math.floorMod(key, 2) == 1;
			int cx = (int) (cell >> 32);
			int cz = (int) cell;
			Station a = ClientMapData.station(cx, cz);
			Station b = east ? ClientMapData.station(cx + 1, cz) : ClientMapData.station(cx, cz + 1);
			if (a == null || b == null)
				continue;
			MapDraw.dashed(g, sx(a.x() + 0.5), sy(a.z() + 0.5), sx(b.x() + 0.5), sy(b.z() + 0.5), 1.6f, PENDING, 2, 4,
				phase);
		}
		List<MapRoute> routes = new ArrayList<>();
		double margin = (casing + 2) / scale;
		double x0 = wx(0) - margin;
		double x1 = wx(mapRight()) + margin;
		double z0 = wz(BAR) - margin;
		double z1 = wz(mapBottom()) + margin;
		for (ClientMapData.Line line : ClientMapData.lines())
			if (line.meets(x0, z0, x1, z1))
				routes.add(line.route());
		for (MapRoute r : routes)
			drawRoute(g, r.summary().line(), casing + (onJourney(r) ? 2 : 0), CASING, false);
		for (MapRoute r : routes) {
			boolean highlight = onJourney(r);
			boolean hover = r == hoveredRoute;
			drawRoute(g, r.summary().line(), core + (highlight ? 1.2f : 0), highlight ? ACCENT : hover ? WHITE : 0, true);
		}
	}

	private boolean onJourney(MapRoute r) {
		return journey != null && journey.routes().contains(r.key());
	}

	/**
	 * One pass over a route's line: its casing in one colour, or its core coloured by section if {@code color} is 0;
	 * tunnels are dashed in the track's colour. Points closer on screen than {@link #MIN_SEGMENT} are drawn as one, and
	 * thin lines get no joints, which a zoomed-out map would not show anyway.
	 */
	private void drawRoute(GuiGraphics g, int[] line, float width, int color, boolean core) {
		boolean joints = width >= 2.5f;
		int start = 0;
		float x1 = sx(line[0] + 0.5);
		float y1 = sy(line[1] + 0.5);
		for (int i = 3; i + 2 < line.length; i += 3) {
			float x2 = sx(line[i] + 0.5);
			float y2 = sy(line[i + 1] + 0.5);
			int section = line[start + 2];
			if (i + 3 < line.length && line[i + 2] == section && Math.abs(x2 - x1) + Math.abs(y2 - y1) < MIN_SEGMENT)
				continue;
			if (Math.max(x1, x2) >= -10 && Math.min(x1, x2) <= mapRight() + 10 && Math.max(y1, y2) >= BAR - 10
				&& Math.min(y1, y2) <= mapBottom() + 10) {
				boolean tunnel = core && color == 0 && section == RouteSummary.TUNNEL;
				int c = !core || color != 0 ? color : section == RouteSummary.BRIDGE ? BRIDGE : tunnel ? TUNNEL : TRACK;
				MapDraw.line(g, x1, y1, x2, y2, width, c);
				if (joints)
					MapDraw.square(g, x2, y2, width / 2, c);
				if (tunnel)
					MapDraw.dashed(g, x1, y1, x2, y2, width, TRACK, 4, 3, 0);
			}
			x1 = x2;
			y1 = y2;
			start = i;
		}
	}

	private static float iconRadius(Hub.Kind kind) {
		return switch (kind) {
		case MEGA -> 6.5f;
		case GRAND -> 5.5f;
		case FREIGHT -> 4.2f;
		default -> 3.6f;
		};
	}

	private float radius(Station s) {
		return iconRadius(s.kind()) * (scale >= 0.6 ? 1.35f : 1);
	}

	static int kindColor(Hub.Kind kind) {
		return 0xFF000000 | Chat.color(kind);
	}

	private void drawStations(GuiGraphics g) {
		long t = Util.getMillis();
		for (Station s : ClientMapData.stations()) {
			float x = sx(s.x() + 0.5);
			float y = sy(s.z() + 0.5);
			if (x < -20 || x > mapRight() + 20 || y < BAR - 20 || y > mapBottom() + 20)
				continue;
			float r = radius(s);
			if (s.equals(selected)) {
				int alpha = (int) (110 + 90 * Math.sin(t / 180.0));
				icon(g, s.kind(), x, y, r + 5 + (float) Math.sin(t / 180.0), (alpha << 24) | 0xFFFFFF, true);
			}
			if (s.equals(journeyFrom))
				icon(g, s.kind(), x, y, r + 4, ACCENT, true);
			drawIcon(g, s.kind(), x, y, r);
			if (journey != null && journey.stops(s))
				icon(g, s.kind(), x, y, r + 2.5f, ACCENT, true);
			else if (s.equals(hovered))
				icon(g, s.kind(), x, y, r + 2.5f, WHITE, true);
		}
	}

	private float trainWidth() {
		return (float) Mth.clamp(2.2 + scale * 4, 3, 8);
	}

	/**
	 * Each carriage a thick stroke in its train's colour over a dark casing, the front a dot that stays visible when
	 * the map is zoomed far out. A train moving backwards has its front at the other end.
	 */
	private void drawTrains(GuiGraphics g) {
		long now = Util.getMillis();
		float w = trainWidth();
		for (MapTrains.Train t : ClientTrainData.trains()) {
			float[] p = ClientTrainData.points(t, now);
			if (p.length < 4 || !nearMap(p))
				continue;
			boolean picked = t == hoveredTrain || t.id().equals(followed);
			int color = 0xFF000000 | t.color();
			for (int i = 0; i + 3 < p.length; i += 4) {
				float[] c = carriage(p, i);
				MapDraw.line(g, c[0], c[1], c[2], c[3], w + (picked ? 4.4f : 2.4f), picked ? WHITE : CASING);
			}
			for (int i = 0; i + 3 < p.length; i += 4) {
				float[] c = carriage(p, i);
				MapDraw.line(g, c[0], c[1], c[2], c[3], w, t.derailed() ? MUTED : color);
			}
			float[] head = head(t, p);
			float r = Math.max(2.6f, w * 0.6f);
			MapDraw.square(g, head[0], head[1], r + 1.3f, CASING);
			MapDraw.square(g, head[0], head[1], r, WHITE);
			MapDraw.square(g, head[0], head[1], r * 0.5f, color);
		}
	}

	/** A carriage on screen from its wheels, stretched to its ends: the wheels sit a block or two inside them. */
	private float[] carriage(float[] p, int i) {
		double dx = p[i + 2] - p[i];
		double dz = p[i + 3] - p[i + 1];
		double len = Math.max(1e-3, Math.hypot(dx, dz));
		double ext = 1.5 / len;
		return new float[] { sx(p[i] - dx * ext), sy(p[i + 1] - dz * ext), sx(p[i + 2] + dx * ext),
			sy(p[i + 3] + dz * ext) };
	}

	/** Where the train's front is on screen: the end it is moving towards. */
	private float[] head(MapTrains.Train t, float[] p) {
		if (t.speed() < 0)
			return new float[] { sx(p[p.length - 2]), sy(p[p.length - 1]) };
		return new float[] { sx(p[0]), sy(p[1]) };
	}

	private boolean nearMap(float[] p) {
		for (int i = 0; i + 1 < p.length; i += 2) {
			float x = sx(p[i]);
			float y = sy(p[i + 1]);
			if (x > -40 && x < mapRight() + 40 && y > BAR - 40 && y < mapBottom() + 40)
				return true;
		}
		return false;
	}

	private static MutableComponent trainState(MapTrains.Train t) {
		if (t.derailed())
			return Component.translatable("railgen.map.train.derailed");
		if (!t.at().isEmpty())
			return Component.translatable("railgen.map.train.at", t.at());
		if (!t.to().isEmpty())
			return Component.translatable("railgen.map.train.to", t.to());
		return Component.translatable("railgen.map.train.idle");
	}

	/** A station's mark: squares for halts and yards, diamonds for the big stations, hollow for abandoned ones. */
	static void drawIcon(GuiGraphics g, Hub.Kind kind, float x, float y, float r) {
		int color = kindColor(kind);
		icon(g, kind, x, y, r + 1.4f, CASING, false);
		switch (kind) {
		case HALT -> MapDraw.square(g, x, y, r, color);
		case FREIGHT -> {
			MapDraw.square(g, x, y, r, color);
			MapDraw.square(g, x, y, r * 0.42f, CASING);
		}
		case ABANDONED -> {
			MapDraw.square(g, x, y, r, 0xFF262C33);
			MapDraw.frame(g, x - r, y - r, x + r, y + r, 1.2f, color);
		}
		case GRAND -> {
			MapDraw.diamond(g, x, y, r, color);
			MapDraw.diamond(g, x, y, r * 0.38f, WHITE);
		}
		case MEGA -> {
			MapDraw.diamond(g, x, y, r, color);
			MapDraw.diamondFrame(g, x, y, r * 0.66f, 1.1f, WHITE);
			MapDraw.diamond(g, x, y, r * 0.25f, WHITE);
		}
		}
	}

	/** The outline or fill of a kind's mark at size {@code r}. */
	private static void icon(GuiGraphics g, Hub.Kind kind, float x, float y, float r, int color, boolean outline) {
		boolean diamond = kind == Hub.Kind.GRAND || kind == Hub.Kind.MEGA;
		if (diamond) {
			if (outline)
				MapDraw.diamondFrame(g, x, y, r, 1.4f, color);
			else
				MapDraw.diamond(g, x, y, r, color);
		} else if (outline)
			MapDraw.frame(g, x - r, y - r, x + r, y + r, 1.4f, color);
		else
			MapDraw.square(g, x, y, r, color);
	}

	private void drawPlayer(GuiGraphics g) {
		Player p = minecraft.player;
		if (p == null || p.level().dimension() != Level.OVERWORLD)
			return;
		float x = sx(p.getX());
		float y = sy(p.getZ());
		double yaw = Math.toRadians(p.getYRot());
		float fx = (float) -Math.sin(yaw);
		float fy = (float) Math.cos(yaw);
		drawArrow(g, x, y, fx, fy, 9, CASING);
		drawArrow(g, x, y, fx, fy, 7, WHITE);
	}

	private static void drawArrow(GuiGraphics g, float x, float y, float fx, float fy, float size, int color) {
		float px = -fy;
		float py = fx;
		float tipX = x + fx * size;
		float tipY = y + fy * size;
		float backX = x - fx * size * 0.55f;
		float backY = y - fy * size * 0.55f;
		float notchX = x - fx * size * 0.2f;
		float notchY = y - fy * size * 0.2f;
		MapDraw.triangle(g, tipX, tipY, backX + px * size * 0.7f, backY + py * size * 0.7f, notchX, notchY, color);
		MapDraw.triangle(g, tipX, tipY, notchX, notchY, backX - px * size * 0.7f, backY - py * size * 0.7f, color);
	}

	private void drawLabels(GuiGraphics g) {
		if (scale * NetworkPlan.CELL >= 110) {
			double x0 = wx(0);
			double z0 = wz(BAR);
			List<int[]> bar = List.of(scaleBarRect());
			for (int cx = NetworkPlan.cellOf((int) Math.floor(x0)); cx * (double) NetworkPlan.CELL < wx(mapRight()); cx++)
				for (int cz = NetworkPlan.cellOf((int) Math.floor(z0)); cz * (double) NetworkPlan.CELL < wz(mapBottom()); cz++) {
					String cell = cx + ", " + cz;
					int lx = (int) sx(cx * NetworkPlan.CELL) + 4;
					int ly = (int) sy(cz * NetworkPlan.CELL) + 4;
					if (!overlaps(bar, new int[] { lx, ly, lx + font.width(cell), ly + 9 }))
						g.drawString(font, cell, lx, ly, FAINT, false);
				}
		}
		List<Station> order = new ArrayList<>();
		for (Station s : ClientMapData.stations()) {
			float x = sx(s.x() + 0.5);
			float y = sy(s.z() + 0.5);
			// a label reaches at most its width beside its station
			if (x > -LABEL_REACH && x < mapRight() + LABEL_REACH && y > BAR - 30 && y < mapBottom() + 30 && labelled(s))
				order.add(s);
		}
		order.sort(Comparator.comparingInt(this::labelPriority));
		List<int[]> placed = obstacles();
		for (Station s : order) {
			boolean important = s.equals(selected) || s.equals(hovered) || journey != null && journey.stops(s);
			int[] rect = labelPlace(s, font.width(s.name()), placed, important);
			if (rect == null)
				continue;
			placed.add(rect);
			g.fill(rect[0], rect[1], rect[2], rect[3], PLATE);
			int color = s.kind() == Hub.Kind.ABANDONED ? MUTED : important ? WHITE : TEXT;
			g.drawString(font, s.name(), rect[0] + 3, rect[1] + 2, color, false);
		}
	}

	/**
	 * Where a station's label goes, as its plate {x0, y0, x1, y1}: right of the station, else left, above or below,
	 * whichever is first clear of the labels placed before and on the map. Null if none is, unless the station matters
	 * now; its label then goes to the right over whatever is there.
	 */
	private int[] labelPlace(Station s, int w, List<int[]> placed, boolean important) {
		float x = sx(s.x() + 0.5);
		float y = sy(s.z() + 0.5);
		float r = radius(s);
		int[][] spots = { { (int) (x + r + 2), (int) (y - 6) }, { (int) (x - r - 2) - w - 6, (int) (y - 6) },
			{ (int) x - w / 2 - 3, (int) (y - r - 3) - 12 }, { (int) x - w / 2 - 3, (int) (y + r + 3) } };
		for (int[] spot : spots) {
			int[] rect = { spot[0], spot[1], spot[0] + w + 6, spot[1] + 12 };
			if (rect[2] >= 0 && rect[0] <= mapRight() && rect[3] >= BAR && rect[1] <= mapBottom() && !overlaps(placed, rect))
				return rect;
		}
		if (!important)
			return null;
		return new int[] { spots[0][0], spots[0][1], spots[0][0] + w + 6, spots[0][1] + 12 };
	}

	/** What labels keep clear of: the trains' fronts, the scale bar, the legend and the search results. */
	private List<int[]> obstacles() {
		List<int[]> rects = new ArrayList<>();
		long now = Util.getMillis();
		float tr = Math.max(2.6f, trainWidth() * 0.6f) + 2;
		for (MapTrains.Train t : ClientTrainData.trains()) {
			float[] p = ClientTrainData.points(t, now);
			if (p.length < 4)
				continue;
			float[] head = head(t, p);
			rects.add(new int[] { (int) (head[0] - tr), (int) (head[1] - tr), (int) (head[0] + tr) + 1, (int) (head[1] + tr) + 1 });
		}
		rects.add(scaleBarRect());
		if (legend)
			rects.add(legendRect());
		if (dropdownShown())
			rects.add(new int[] { dropdownX(), matchesY(), dropdownX() + matchesWidth(), matchesY() + dropdownHeight() });
		return rects;
	}

	private int labelPriority(Station s) {
		if (s.equals(selected))
			return 0;
		if (s.equals(hovered))
			return 1;
		if (journey != null && journey.stops(s))
			return 2;
		return 3 + switch (s.kind()) {
		case MEGA -> 0;
		case GRAND -> 1;
		case FREIGHT -> 2;
		case HALT -> 3;
		case ABANDONED -> 4;
		};
	}

	private boolean labelled(Station s) {
		if (s.equals(selected) || s.equals(hovered) || journey != null && journey.stops(s))
			return true;
		return switch (s.kind()) {
		case MEGA, GRAND -> scale >= 0.075;
		case FREIGHT, HALT -> scale >= 0.1;
		case ABANDONED -> scale >= 0.12;
		};
	}

	private static boolean overlaps(List<int[]> placed, int[] r) {
		for (int[] p : placed)
			if (r[0] < p[2] && r[2] > p[0] && r[1] < p[3] && r[3] > p[1])
				return true;
		return false;
	}

	private void drawTopBar(GuiGraphics g) {
		g.fill(0, 0, width, BAR, BAR_BG);
		g.fill(0, BAR - 1, width, BAR, LINE);
		MapDraw.diamond(g, 13, 13, 5, ACCENT);
		MapDraw.diamond(g, 13, 13, 2, BAR_BG);
		g.flush();
		Component heading = title.copy().withStyle(ChatFormatting.BOLD);
		g.drawString(font, heading, 24, 9, TEXT, false);
		Component counts = Component.translatable("railgen.map.counts", ClientMapData.stations().size(),
			ClientMapData.lines().size(), ClientTrainData.trains().size());
		int x = 24 + font.width(heading) + 8;
		if (x + font.width(counts) < search.getX() - 8)
			g.drawString(font, counts, x, 9, MUTED, false);
	}

	private void drawStatusBar(GuiGraphics g, int mouseX, int mouseY) {
		int y0 = height - STATUS;
		g.fill(0, y0, width, height, BAR_BG);
		g.fill(0, y0, width, y0 + 1, LINE);
		int ty = y0 + 4;
		Component left;
		int leftColor;
		if (inMap(mouseX, mouseY)) {
			int x = (int) Math.floor(wx(mouseX));
			int z = (int) Math.floor(wz(mouseY));
			left = Component.translatable("railgen.map.cursor", x, z, NetworkPlan.cellOf(x), NetworkPlan.cellOf(z));
			leftColor = MUTED;
		} else {
			left = Component.translatable("railgen.map.hint");
			leftColor = FAINT;
		}
		Component middle = null;
		int middleColor = TEXT;
		if (message != null && Util.getMillis() < messageUntil)
			middle = message;
		else if (searching != null) {
			middle = Component.translatable("railgen.map.searching", searching);
			middleColor = ACCENT;
		} else if (journeyFrom != null) {
			middle = Component.translatable("railgen.map.pick_destination_from", journeyFrom.name());
			middleColor = ACCENT;
		} else if (followed != null && ClientTrainData.find(followed) != null) {
			middle = Component.translatable("railgen.map.following", ClientTrainData.find(followed).name());
			middleColor = ACCENT;
		} else if (minecraft.player != null && minecraft.player.level().dimension() != Level.OVERWORLD) {
			middle = Component.translatable("railgen.map.not_overworld");
			middleColor = MUTED;
		} else if (tooFar(NetworkPlan.cellOf((int) Math.floor(viewX)), NetworkPlan.cellOf((int) Math.floor(viewZ)))) {
			middle = Component.translatable("railgen.map.too_far");
			middleColor = MUTED;
		}
		int middleLeft = middle == null ? Integer.MAX_VALUE : mapRight() / 2 - font.width(middle) / 2;
		// the message matters more than where the cursor is; the two never overlap
		if (6 + font.width(left) + 8 <= middleLeft)
			g.drawString(font, left, 6, ty, leftColor, false);
		if (middle != null)
			g.drawCenteredString(font, middle, mapRight() / 2, ty, middleColor);
		int pending = ClientMapData.pendingRoutes().size();
		if (pending > 0) {
			// the dots move, the text does not
			Component loading = Component.translatable("railgen.map.loading", pending);
			int x = width - 6 - font.width(loading) - font.width("...");
			g.drawString(font, loading, x, ty, ACCENT, false);
			g.drawString(font, ".".repeat((int) (Util.getMillis() / 400 % 4)), x + font.width(loading), ty, ACCENT, false);
		}
	}

	/** The scale bar's length on screen and in blocks: the longest round length up to 100 pixels. */
	private int[] scaleBar() {
		int blocks = SCALE_LENGTHS[0];
		for (int length : SCALE_LENGTHS)
			if (length * scale <= 100)
				blocks = length;
		return new int[] { (int) Math.round(blocks * scale), blocks };
	}

	/** The scale bar's plate, in the bottom right corner of the map. */
	private int[] scaleBarRect() {
		int[] bar = scaleBar();
		int right = mapRight() - 8;
		int w = Math.max(bar[0], font.width(Chat.distance(bar[1]))) + 8;
		return new int[] { right - w, mapBottom() - 30, right, mapBottom() - 8 };
	}

	/** A bar of a round length with the length above it, to judge distances on the map by. */
	private void drawScaleBar(GuiGraphics g) {
		int[] bar = scaleBar();
		int[] plate = scaleBarRect();
		Component length = Chat.distance(bar[1]);
		int x1 = plate[2] - 4;
		int x0 = x1 - bar[0];
		int y = plate[3] - 6;
		g.fill(plate[0], plate[1], plate[2], plate[3], PLATE);
		g.fill(x0, y, x1, y + 2, TEXT);
		g.fill(x0, y - 2, x0 + 1, y + 2, TEXT);
		g.fill(x1 - 1, y - 2, x1, y + 2, TEXT);
		g.drawString(font, length, x1 - font.width(length), plate[1] + 3, TEXT, false);
	}

	private void drawPanel(GuiGraphics g, int mouseX, int mouseY) {
		Station s = selected;
		int x0 = width - PANEL;
		int x = x0 + 10;
		int right = width - 10;
		int bottom = panelButtonsY() - 6;
		g.fill(x0, BAR, width, height - STATUS, PANEL_BG);
		g.fill(x0, BAR, x0 + 1, height - STATUS, LINE);
		links.clear();
		int y = BAR + 10;
		drawIcon(g, s.kind(), x + 4, y + 4, 4);
		g.flush();
		g.drawString(font, Chat.kind(s.kind()), x + 13, y, kindColor(s.kind()), false);
		y += 14;
		for (FormattedCharSequence line : font.split(Component.literal(s.name()).withStyle(ChatFormatting.BOLD), PANEL - 20)) {
			g.drawString(font, line, x, y, WHITE, false);
			y += 10;
		}
		y += 6;
		y = row(g, x, right, y, Component.translatable("railgen.map.position"),
			Component.literal(s.x() + ", " + s.y() + ", " + s.z()));
		Player p = minecraft.player;
		if (p != null && p.level().dimension() == Level.OVERWORLD)
			y = row(g, x, right, y, Component.translatable("railgen.map.distance"),
				Chat.distance(Math.hypot(s.x() + 0.5 - p.getX(), s.z() + 0.5 - p.getZ())).append(" ").append(
					Chat.direction(s.x() + 0.5 - p.getX(), s.z() + 0.5 - p.getZ())));
		y = row(g, x, right, y, Component.translatable("railgen.map.tracks"), Component.literal(
			String.valueOf(s.kind().tracks())));
		y = row(g, x, right, y, Component.translatable("railgen.map.cell"),
			Component.literal(s.cellX() + ", " + s.cellZ()));
		y += 6;
		y = header(g, x, right, y, Component.translatable("railgen.map.lines"));
		for (Dir side : new Dir[] { Dir.N, Dir.E, Dir.S, Dir.W }) {
			if (y > bottom - ROW)
				break;
			g.drawString(font, Chat.side(side), x, y, MUTED, false);
			int nameX = x + 34;
			MapRoute route = ClientMapData.route(s.cellX(), s.cellZ(), side);
			Station other = ClientMapData.station(s.cellX() + side.dx, s.cellZ() + side.dz);
			if (route == null) {
				g.drawString(font, Component.translatable(ClientMapData.requested(s.cellX(), s.cellZ(), side)
					? "railgen.map.planning_line" : "railgen.map.unknown"), nameX, y, FAINT, false);
			} else if (route.summary() == null || other == null) {
				g.drawString(font, Component.translatable("railgen.map.no_line"), nameX, y, FAINT, false);
			} else {
				Component length = Chat.distance(route.summary().length());
				int lengthX = right - font.width(length);
				y = link(g, other, nameX, y, lengthX - 6, mouseX, mouseY);
				g.drawString(font, length, lengthX, y - ROW, MUTED, false);
				continue;
			}
			y += ROW;
		}
		if (journey != null && y < bottom - 3 * ROW) {
			y += 6;
			y = header(g, x, right, y, Component.translatable("railgen.map.journey"));
			g.drawString(font, Component.translatable("railgen.map.journey_summary", Chat.distance(journey.length()),
				journey.stops().size() - 1), x, y, ACCENT, false);
			y += ROW + 2;
			// one stop a line, with the length of the leg that reaches it on the right
			List<Station> stops = journey.stops();
			int rows = Math.max(1, (bottom - y) / ROW);
			int shown = stops.size() <= rows ? stops.size() : rows - 1;
			for (int i = 0; i < shown; i++) {
				Station stop = stops.get(i);
				if (i + 1 < shown)
					g.fill(x + 3, y + 6, x + 4, y + ROW + 2, RULE);
				MapDraw.square(g, x + 3.5f, y + 3.5f, 2.5f, kindColor(stop.kind()));
				g.flush();
				int limit = right;
				if (i > 0) {
					Component leg = Component.literal("+").append(Chat.distance(journey.legs().get(i - 1)));
					limit = right - font.width(leg) - 6;
					g.drawString(font, leg, right - font.width(leg), y, FAINT, false);
				}
				y = link(g, stop, x + 10, y, limit, mouseX, mouseY);
			}
			if (shown < stops.size())
				g.drawString(font, Component.translatable("railgen.map.more_stops", stops.size() - shown), x + 10, y,
					MUTED, false);
		}
	}

	/** A label on the left and its value on the right. */
	private int row(GuiGraphics g, int x, int right, int y, Component label, Component value) {
		g.drawString(font, label, x, y, MUTED, false);
		g.drawString(font, value, right - font.width(value), y, TEXT, false);
		return y + ROW;
	}

	private int header(GuiGraphics g, int x, int right, int y, Component text) {
		Component t = text.copy().withStyle(ChatFormatting.BOLD);
		g.drawString(font, t, x, y, TEXT, false);
		g.fill(x + font.width(t) + 6, y + 4, right, y + 5, LINE);
		return y + ROW + 2;
	}

	/** A station's name that selects it when clicked, cut to fit before {@code limit}. */
	private int link(GuiGraphics g, Station station, int x, int y, int limit, int mouseX, int mouseY) {
		String name = font.plainSubstrByWidth(station.name(), limit - x);
		int w = font.width(name);
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y - 1 && mouseY < y + 9;
		MutableComponent text = Component.literal(name);
		if (hover)
			text.withStyle(ChatFormatting.UNDERLINE);
		g.drawString(font, text, x, y, hover ? WHITE : kindColor(station.kind()), false);
		links.add(new Link(x, y - 1, x + w, y + 9, station));
		return y + ROW;
	}

	private int[] legendRect() {
		int h = (Hub.Kind.values().length + 8) * ROW + 12;
		return new int[] { 8, mapBottom() - 8 - h, 8 + 150, mapBottom() - 8 };
	}

	private void drawLegend(GuiGraphics g) {
		int[] rect = legendRect();
		int x0 = rect[0];
		g.fill(x0, rect[1], rect[2], rect[3], PANEL_BG);
		MapDraw.frame(g, x0, rect[1], rect[2], rect[3], 1, LINE);
		int y = rect[1] + 7;
		Hub.Kind[] kinds = { Hub.Kind.MEGA, Hub.Kind.GRAND, Hub.Kind.FREIGHT, Hub.Kind.HALT, Hub.Kind.ABANDONED };
		for (Hub.Kind k : kinds) {
			drawIcon(g, k, x0 + 12, y + 4, iconRadius(k) * 0.8f);
			g.flush();
			g.drawString(font, Chat.kind(k), x0 + 24, y, TEXT, false);
			y += ROW;
		}
		y += 3;
		legendLine(g, x0, y, TRACK, "railgen.map.legend.track");
		legendLine(g, x0, y += ROW, BRIDGE, "railgen.map.legend.bridge");
		legendLine(g, x0, y += ROW, TUNNEL, "railgen.map.legend.tunnel");
		legendLine(g, x0, y += ROW, PENDING, "railgen.map.legend.planning");
		legendLine(g, x0, y += ROW, ACCENT, "railgen.map.legend.journey");
		y += ROW;
		MapDraw.line(g, x0 + 5, y + 4, x0 + 19, y + 4, 5.4f, CASING);
		MapDraw.line(g, x0 + 5, y + 4, x0 + 19, y + 4, 3, 0xFF5B8CFF);
		MapDraw.square(g, x0 + 5, y + 4, 3.9f, CASING);
		MapDraw.square(g, x0 + 5, y + 4, 2.6f, WHITE);
		g.flush();
		g.drawString(font, Component.translatable("railgen.map.legend.train"), x0 + 24, y, TEXT, false);
		y += ROW;
		MapDraw.rect(g, x0 + 5, y + 1, x0 + 19, y + 8, 0xFF34492E);
		MapDraw.rect(g, x0 + 12, y + 1, x0 + 19, y + 5, 0xFF26405E);
		g.flush();
		g.drawString(font, Component.translatable("railgen.map.legend.terrain"), x0 + 24, y, TEXT, false);
		y += ROW;
		drawArrow(g, x0 + 12, y + 4, 0, -1, 6, WHITE);
		g.flush();
		g.drawString(font, Component.translatable("railgen.map.legend.you"), x0 + 24, y, TEXT, false);
	}

	/** A line of the legend in one of the map's line colours, drawn as the map draws it. */
	private void legendLine(GuiGraphics g, int x0, int y, int color, String key) {
		MapDraw.line(g, x0 + 5, y + 4, x0 + 19, y + 4, 4.5f, CASING);
		if (color == PENDING)
			MapDraw.dashed(g, x0 + 5, y + 4, x0 + 19, y + 4, 1.6f, PENDING, 2, 4, 0);
		else
			MapDraw.line(g, x0 + 5, y + 4, x0 + 19, y + 4, 2.2f, color);
		if (color == TUNNEL)
			MapDraw.dashed(g, x0 + 5, y + 4, x0 + 19, y + 4, 2.2f, TRACK, 4, 3, 0);
		g.flush();
		g.drawString(font, Component.translatable(key), x0 + 24, y, TEXT, false);
	}

	/** Rows under the search box: the stations on the map that match, then one to search the whole network. */
	private int matchRows() {
		return search == null || query().isEmpty() ? 0 : matches.size() + 1;
	}

	private boolean dropdownShown() {
		return matchRows() > 0 && search.isFocused();
	}

	private int dropdownX() {
		return Math.min(search.getX(), width - matchesWidth() - 4);
	}

	private int matchesY() {
		return search.getY() + search.getHeight() + 2;
	}

	/** Wide enough for the row that searches the network, within the screen. */
	private int matchesWidth() {
		int w = Math.max(search.getWidth() + 60, 200);
		if (!query().isEmpty())
			w = Math.max(w, font.width(searchNetworkRow(query())) + 26);
		return Math.min(w, width - 8);
	}

	private static Component searchNetworkRow(String name) {
		return Component.translatable("railgen.map.search_network", name);
	}

	private int dropdownHeight() {
		return matchRows() * 14 + 4;
	}

	private void drawMatches(GuiGraphics g, int mouseX, int mouseY) {
		if (!dropdownShown())
			return;
		int x0 = dropdownX();
		int y0 = matchesY();
		int w = matchesWidth();
		int h = dropdownHeight();
		g.pose().pushPose();
		g.pose().translate(0, 0, 300);
		g.fill(x0, y0, x0 + w, y0 + h, 0xF8161B22);
		MapDraw.frame(g, x0, y0, x0 + w, y0 + h, 1, LINE);
		for (int i = 0; i < matches.size(); i++) {
			Station s = matches.get(i);
			int y = y0 + 2 + i * 14;
			boolean hover = mouseX >= x0 && mouseX < x0 + w && mouseY >= y && mouseY < y + 14;
			if (hover)
				g.fill(x0 + 1, y, x0 + w - 1, y + 14, 0xFF21262D);
			drawIcon(g, s.kind(), x0 + 9, y + 7, iconRadius(s.kind()) * 0.75f);
			g.flush();
			g.drawString(font, s.name(), x0 + 20, y + 3, hover ? WHITE : TEXT, false);
			Player p = minecraft.player;
			boolean here = p != null && p.level().dimension() == Level.OVERWORLD;
			Component d = Chat.distance(Math.hypot(s.x() - (here ? p.getX() : viewX), s.z() - (here ? p.getZ() : viewZ)));
			g.drawString(font, d, x0 + w - 6 - font.width(d), y + 3, MUTED, false);
		}
		// Enter takes the first row, so with nothing on the map it searches the network
		int y = y0 + 2 + matches.size() * 14;
		boolean hover = mouseX >= x0 && mouseX < x0 + w && mouseY >= y && mouseY < y + 14;
		if (hover)
			g.fill(x0 + 1, y, x0 + w - 1, y + 14, 0xFF21262D);
		if (!matches.isEmpty())
			g.fill(x0 + 6, y, x0 + w - 6, y + 1, LINE);
		String name = query();
		int room = w - 26 - font.width(searchNetworkRow(""));
		if (font.width(name) > room)
			name = font.plainSubstrByWidth(name, room - font.width("…")) + "…";
		g.drawString(font, searchNetworkRow(name), x0 + 20, y + 3, hover || matches.isEmpty() ? ACCENT : MUTED, false);
		g.pose().popPose();
	}

	private void drawTooltip(GuiGraphics g, int mouseX, int mouseY) {
		if (pressed && dragged)
			return;
		List<Component> lines = new ArrayList<>();
		if (hoveredTrain != null) {
			MapTrains.Train t = hoveredTrain;
			lines.add(t.name().copy().withStyle(ChatFormatting.BOLD).withColor(t.color()));
			lines.add(trainState(t).withColor(TEXT & 0xFFFFFF));
			lines.add(Component.translatable("railgen.map.train.speed", Math.round(Math.abs(t.speed()) * 3.6f),
				t.points().length / 4).withColor(MUTED & 0xFFFFFF));
			lines.add(Component.translatable(t.id().equals(followed) ? "railgen.map.train.click_unfollow"
				: "railgen.map.train.click_follow").withColor(FAINT & 0xFFFFFF));
		} else if (hovered != null) {
			Station s = hovered;
			lines.add(Component.literal(s.name()).withStyle(ChatFormatting.BOLD).withColor(kindColor(s.kind()) & 0xFFFFFF));
			lines.add(Chat.kind(s.kind()).withColor(MUTED & 0xFFFFFF));
			lines.add(Component.translatable("railgen.chat.position", s.x(), s.y(), s.z()).withColor(TEXT & 0xFFFFFF));
			if (journeyFrom != null && !journeyFrom.equals(s))
				lines.add(Component.translatable("railgen.map.click_journey").withColor(ACCENT & 0xFFFFFF));
			else
				lines.add(Component.translatable("railgen.map.click_select").withColor(FAINT & 0xFFFFFF));
		} else if (hoveredRoute != null && hoveredRoute.summary() != null) {
			MapRoute r = hoveredRoute;
			RouteSummary s = r.summary();
			Station a = ClientMapData.station(r.cellX(), r.cellZ());
			Station b = r.east() ? ClientMapData.station(r.cellX() + 1, r.cellZ())
				: ClientMapData.station(r.cellX(), r.cellZ() + 1);
			if (a != null && b != null)
				lines.add(Component.literal(a.name() + "  ⇄  " + b.name()).withStyle(ChatFormatting.BOLD)
					.withColor(TEXT & 0xFFFFFF));
			lines.add(Component.translatable("railgen.map.route.length", Chat.distance(s.length())).withColor(TEXT & 0xFFFFFF));
			lines.add(Component.translatable("railgen.map.route.height", s.minY(), s.maxY()).withColor(MUTED & 0xFFFFFF));
			lines.add(Component.translatable("railgen.map.route.works", Chat.distance(s.bridged()),
				Chat.distance(s.tunnelled())).withColor(MUTED & 0xFFFFFF));
			if (s.huts() > 0)
				lines.add(Component.translatable("railgen.map.route.huts", s.huts()).withColor(MUTED & 0xFFFFFF));
		}
		if (!lines.isEmpty())
			g.renderComponentTooltip(font, lines, mouseX, mouseY);
	}

	// ---- input -----------------------------------------------------------------------------------------------------

	/**
	 * What is under the mouse: a train first, as trains stop at the stations and would be hidden under them, then a
	 * station, then a line. Stations and lines are looked for again only when the mouse, the view or the data changed.
	 */
	private void updateHover(int mouseX, int mouseY) {
		hovered = null;
		hoveredRoute = null;
		hoveredTrain = null;
		if (!inMap(mouseX, mouseY) || pressed && dragged || overMatches(mouseX, mouseY))
			return;
		hoveredTrain = trainAt(mouseX, mouseY);
		if (hoveredTrain != null)
			return;
		HoverInput input = new HoverInput(mouseX, mouseY, viewX, viewZ, scale, mapRight(), ClientMapData.version());
		if (!input.equals(hoverInput)) {
			hoverInput = input;
			stationUnderMouse = stationAt(mouseX, mouseY);
			routeUnderMouse = stationUnderMouse == null ? routeAt(mouseX, mouseY) : null;
		}
		hovered = stationUnderMouse;
		hoveredRoute = routeUnderMouse;
	}

	private MapTrains.Train trainAt(int mouseX, int mouseY) {
		MapTrains.Train found = null;
		double nearest = trainWidth() / 2 + 3;
		long now = Util.getMillis();
		for (MapTrains.Train t : ClientTrainData.trains()) {
			float[] p = ClientTrainData.points(t, now);
			for (int i = 0; i + 3 < p.length; i += 4) {
				float[] c = carriage(p, i);
				double d = segmentDistance(mouseX, mouseY, c[0], c[1], c[2], c[3]);
				if (d < nearest) {
					nearest = d;
					found = t;
				}
			}
			if (p.length >= 4) {
				float[] head = head(t, p);
				double d = Math.hypot(head[0] - mouseX, head[1] - mouseY) - 2;
				if (d < nearest) {
					nearest = d;
					found = t;
				}
			}
		}
		return found;
	}

	private Station stationAt(int mouseX, int mouseY) {
		Station found = null;
		double best = Double.MAX_VALUE;
		for (Station s : ClientMapData.stations()) {
			double d = Math.hypot(sx(s.x() + 0.5) - mouseX, sy(s.z() + 0.5) - mouseY);
			if (d <= radius(s) + 3 && d < best) {
				best = d;
				found = s;
			}
		}
		return found;
	}

	/** The line within 4 pixels of the mouse, nearest first; only lines whose box reaches that far are looked at. */
	private MapRoute routeAt(int mouseX, int mouseY) {
		MapRoute found = null;
		double best = 4;
		double reach = best / scale;
		double x = wx(mouseX);
		double z = wz(mouseY);
		for (ClientMapData.Line l : ClientMapData.lines()) {
			if (!l.meets(x - reach, z - reach, x + reach, z + reach))
				continue;
			int[] line = l.route().summary().line();
			for (int i = 0; i + 3 < line.length; i += 3) {
				double d = segmentDistance(mouseX, mouseY, sx(line[i] + 0.5), sy(line[i + 1] + 0.5), sx(line[i + 3] + 0.5),
					sy(line[i + 4] + 0.5));
				if (d < best) {
					best = d;
					found = l.route();
				}
			}
		}
		return found;
	}

	private static double segmentDistance(double px, double py, double x1, double y1, double x2, double y2) {
		double dx = x2 - x1;
		double dy = y2 - y1;
		double len2 = dx * dx + dy * dy;
		double t = len2 == 0 ? 0 : Mth.clamp(((px - x1) * dx + (py - y1) * dy) / len2, 0, 1);
		return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
	}

	private boolean overMatches(double mouseX, double mouseY) {
		if (!dropdownShown())
			return false;
		int x0 = dropdownX();
		return mouseX >= x0 && mouseX < x0 + matchesWidth() && mouseY >= matchesY()
			&& mouseY < matchesY() + dropdownHeight();
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (overMatches(mouseX, mouseY)) {
			int i = (int) ((mouseY - matchesY() - 2) / 14);
			if (i >= 0 && i < matches.size())
				pick(matches.get(i));
			else if (i == matches.size())
				searchNetwork(query());
			return true;
		}
		if (super.mouseClicked(mouseX, mouseY, button))
			return true;
		setFocused(null);
		if (selected != null && mouseX >= width - PANEL && mouseY >= BAR && mouseY < height - STATUS) {
			for (Link l : links)
				if (l.contains(mouseX, mouseY)) {
					select(l.station(), true);
					break;
				}
			return true;
		}
		if (!inMap(mouseX, mouseY))
			return false;
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			pressed = true;
			dragged = false;
			pressX = mouseX;
			pressY = mouseY;
		} else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
			if (journeyFrom != null)
				journeyFrom = null;
			else if (journey != null)
				journey = null;
			else
				select(null, false);
			rebuildPanel();
		}
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
		if (pressed && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			if (!dragged && Math.hypot(mouseX - pressX, mouseY - pressY) < 3)
				return true;
			dragged = true;
			followed = null;
			viewX -= dragX / scale;
			viewZ -= dragY / scale;
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (pressed && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			pressed = false;
			if (!dragged)
				clickMap(mouseX, mouseY);
			dragged = false;
			return true;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (inMap(mouseX, mouseY) && !overMatches(mouseX, mouseY)) {
			zoom(Math.pow(1.2, scrollY), mouseX, mouseY);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void zoom(double factor, double px, double py) {
		double x = wx(px);
		double z = wz(py);
		scale = clampScale(scale * factor);
		viewX = x - (px - centreX()) / scale;
		viewZ = z - (py - centreY()) / scale;
	}

	private void clickMap(double mouseX, double mouseY) {
		updateHover((int) mouseX, (int) mouseY);
		if (hoveredTrain != null) {
			boolean stop = hoveredTrain.id().equals(followed);
			followed = stop ? null : hoveredTrain.id();
			if (!stop && scale < 0.5)
				scale = 0.5;
			return;
		}
		Station s = hovered;
		if (s == null) {
			if (journeyFrom == null)
				select(null, false);
			return;
		}
		long now = Util.getMillis();
		boolean twice = s.equals(lastClicked) && now - lastClick < 350;
		lastClick = now;
		lastClicked = s;
		if (journeyFrom != null && !journeyFrom.equals(s)) {
			planJourney(journeyFrom, s);
			journeyFrom = null;
		}
		select(s, twice);
	}

	private void select(Station station, boolean centre) {
		double before = centreX();
		selected = station;
		// keep the map still on screen while the panel opens or closes
		viewX += (centreX() - before) / scale;
		scale = clampScale(scale);
		if (centre && station != null) {
			viewX = station.x() + 0.5;
			viewZ = station.z() + 0.5;
		}
		rebuildPanel();
	}

	private void pick(Station station) {
		closeSearch();
		select(station, true);
		if (scale < FOUND_SCALE)
			scale = FOUND_SCALE;
	}

	private void closeSearch() {
		search.setValue("");
		search.setFocused(false);
		setFocused(null);
		matches = List.of();
	}

	private void focusSearch() {
		setFocused(search);
		search.setFocused(true);
	}

	private void centreOnPlayer() {
		followed = null;
		Player p = minecraft.player;
		if (p == null)
			return;
		double s = p.level().dimensionType().coordinateScale();
		viewX = p.getX() * s;
		viewZ = p.getZ() * s;
	}

	// ---- for DevShots: drive the map without a mouse -----------------------------------------------------------

	void devSelect(Station station) {
		select(station, true);
	}

	void devJourney(Station from, Station to) {
		planJourney(from, to);
		select(to, false);
	}

	/** Follows a train of the mod, or any train; false if there is none yet. */
	boolean devFollowTrain() {
		MapTrains.Train pick = null;
		for (MapTrains.Train t : ClientTrainData.trains())
			if (pick == null || t.ours() && !pick.ours())
				pick = t;
		if (pick == null)
			return false;
		followed = pick.id();
		if (scale < 0.5)
			scale = 0.5;
		return true;
	}

	/** Hovers the followed train's front carriage, to see its tooltip. */
	void devHoverFollowed() {
		MapTrains.Train t = followed == null ? null : ClientTrainData.find(followed);
		if (t == null) {
			devMouse = null;
			return;
		}
		float[] c = carriage(ClientTrainData.points(t, Util.getMillis()), 0);
		devMouse = new double[] { (c[0] + c[2]) / 2, (c[1] + c[3]) / 2 };
	}

	void devLegend(boolean show) {
		legend = show;
	}

	void devZoom(double pixelsPerBlock) {
		scale = clampScale(pixelsPerBlock);
	}

	void devSearch(String text) {
		focusSearch();
		search.setValue(text);
	}

	/** Searches the whole network for what is in the search box, as its last row does. */
	void devSearchNetwork() {
		searchNetwork(query());
	}

	void devCentre(double x, double z) {
		followed = null;
		viewX = x;
		viewZ = z;
	}

	Station devSelected() {
		return selected;
	}

	/** Where the mouse is taken to be while set, to see the tooltips; null for the real mouse. */
	private double[] devMouse;

	void devHover(Station station) {
		devMouse = station == null ? null : new double[] { sx(station.x() + 0.5), sy(station.z() + 0.5) };
	}

	/** Hovers the middle of the longest segment of a route on screen. */
	void devHoverRoute() {
		double best = 0;
		for (ClientMapData.Line l : ClientMapData.lines()) {
			int[] line = l.route().summary().line();
			for (int i = 0; i + 3 < line.length; i += 3) {
				double x = (sx(line[i] + 0.5) + sx(line[i + 3] + 0.5)) / 2;
				double y = (sy(line[i + 1] + 0.5) + sy(line[i + 4] + 0.5)) / 2;
				double len = Math.hypot(line[i + 3] - line[i], line[i + 4] - line[i + 1]);
				if (inMap(x, y) && x < mapRight() - 140 && len > best) {
					best = len;
					devMouse = new double[] { x, y };
				}
			}
		}
	}

	@Override
	public boolean keyPressed(int key, int scanCode, int modifiers) {
		swallowNextChar = false;
		if (search.isFocused()) {
			if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
				if (!matches.isEmpty())
					pick(matches.getFirst());
				else if (!query().isEmpty())
					searchNetwork(query());
				return true;
			}
			if (key == GLFW.GLFW_KEY_ESCAPE) {
				search.setFocused(false);
				setFocused(null);
				return true;
			}
			return super.keyPressed(key, scanCode, modifiers);
		}
		// the map's own key closes it, whichever key it is bound to
		if (RailgenClient.OPEN_MAP.matches(key, scanCode)) {
			onClose();
			return true;
		}
		if (!mapKey(key))
			return super.keyPressed(key, scanCode, modifiers);
		swallowNextChar = true;
		return true;
	}

	/**
	 * Acts on a key by where it is on the keyboard; false if the map has no use for it. Keys that stand for what they
	 * type, such as + and /, are taken in {@link #charTyped}, as they lie elsewhere on other layouts.
	 */
	private boolean mapKey(int key) {
		double step = 48 / scale;
		switch (key) {
		case GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_HOME -> centreOnPlayer();
		case GLFW.GLFW_KEY_KP_ADD -> zoom(1.25, centreX(), centreY());
		case GLFW.GLFW_KEY_KP_SUBTRACT -> zoom(1 / 1.25, centreX(), centreY());
		case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A -> pan(-step, 0);
		case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> pan(step, 0);
		case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> pan(0, -step);
		case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> pan(0, step);
		case GLFW.GLFW_KEY_L -> legend = !legend;
		case GLFW.GLFW_KEY_T -> toggleTerrain();
		case GLFW.GLFW_KEY_F -> focusSearch();
		case GLFW.GLFW_KEY_DELETE, GLFW.GLFW_KEY_BACKSPACE -> {
			journey = null;
			journeyFrom = null;
			rebuildPanel();
		}
		default -> {
			return false;
		}
		}
		return true;
	}

	@Override
	public boolean charTyped(char c, int modifiers) {
		// a key the map acted on would type its character into the search box it may just have focused
		if (swallowNextChar) {
			swallowNextChar = false;
			return true;
		}
		if (search.isFocused())
			return super.charTyped(c, modifiers);
		switch (c) {
		case '+', '=' -> zoom(1.25, centreX(), centreY());
		case '-' -> zoom(1 / 1.25, centreX(), centreY());
		case '/' -> focusSearch();
		default -> {
			return super.charTyped(c, modifiers);
		}
		}
		return true;
	}

	private void pan(double dx, double dz) {
		followed = null;
		viewX += dx;
		viewZ += dz;
	}
}
