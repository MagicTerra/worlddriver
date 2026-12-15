package net.magicterra.worlddriver.bot.stagewright.kit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.magicterra.stagewright.test.Game;
import net.magicterra.stagewright.test.Plot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;

/**
 * The terrain of a built benchmark course: the course as {@code bench.py setup} built it in the Lab world, saved as a
 * structure file under {@code stagewright/courses/<course>.nbt} on the test class path, so that placing it in a plot,
 * which is all air, gives the course cell for cell; the air in the box is saved or left out, which makes no difference
 * there. It is the terrain the human ran on, so the markers {@code bench.py markers} placed (the beacons under the
 * checkpoints and the glass that tints their beams) are in it. The test placing it names where the file's minimum
 * corner stood in the Lab world, the corner of the course file's {@code terrain.box}; {@link #place} answers how far
 * that moves the course, for {@link RouteCourse#shifted}.
 *
 * <p>A place a test reproduces, copied out of a save where something went wrong there, is the same kind of file under
 * {@code stagewright/terrain/<name>.nbt}, placed by {@link #placeSaved}.
 *
 * <p>A course on natural terrain is too large for a plot and for a structure file: its box is saved as a
 * {@link Schematic} under {@code stagewright/courses/<course>.schem} and placed at its own positions, or shifted, in a
 * scene's own world by {@link #placeSchematic}.
 */
public final class CourseTerrain {

    private CourseTerrain() {}

    /**
     * Place {@code course}'s terrain in {@code plot} with its minimum corner at relative {@code (x, y, z)}, and answer
     * how far that moves the course from where the bench ran it: {@code corner}, the export's minimum corner in the Lab
     * world, to the plot's cell.
     */
    public static BlockPos place(Plot plot, String course, BlockPos corner, int x, int y, int z) {
        plot.structure(file("courses", course), x, y, z);
        return plot.at(x, y, z).subtract(corner);
    }

    /**
     * Place the saved terrain {@code name} as {@link #place} does a course, answering how far that moves it from
     * {@code corner}, the box's minimum corner in the save it was copied from.
     */
    public static BlockPos placeSaved(Plot plot, String name, BlockPos corner, int x, int y, int z) {
        plot.structure(file("terrain", name), x, y, z);
        return plot.at(x, y, z).subtract(corner);
    }

    /**
     * Place {@code course}'s schematic in the overworld with its minimum corner at {@code corner}, and answer the size
     * of the box it fills.
     */
    public static Vec3i placeSchematic(Game game, String course, BlockPos corner) {
        Schematic s = Schematic.read("courses", course);
        s.place(game, corner);
        return s.size();
    }

    /**
     * The structure file {@code name} under {@code directory}, copied out of the class path into the game's working
     * directory: a plot reads a structure from a file, and in a packaged testmod the resource is not one.
     */
    private static Path file(String directory, String name) {
        String resource = "/stagewright/" + directory + "/" + name + ".nbt";
        Path out = Path.of(directory, name + ".nbt");
        try (InputStream in = CourseTerrain.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("the testmod has no terrain " + resource);
            }
            Files.createDirectories(out.getParent());
            Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot copy " + resource + " to " + out.toAbsolutePath(), e);
        }
        return out;
    }
}
