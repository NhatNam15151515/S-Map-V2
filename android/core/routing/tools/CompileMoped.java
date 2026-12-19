import com.graphhopper.jackson.Jackson;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.weighting.TurnCostProvider;
import com.graphhopper.routing.weighting.custom.CustomModelParser;
import com.graphhopper.util.CustomModel;
import java.nio.file.Files;
import java.nio.file.Path;

// Run with the build JDK. ART cannot load the JVM bytecode emitted by Janino at runtime.
class CompileMoped {
    public static void main(String[] args) throws Exception {
        var model = Jackson.newObjectMapper().readValue(Path.of(args[0]).toFile(), CustomModel.class);
        var temp = Files.createTempDirectory(Files.createDirectories(Path.of(args[1])), "model");
        System.setProperty("org.codehaus.janino.source_debugging.enable", "true");
        System.setProperty("org.codehaus.janino.source_debugging.dir", temp.toString());
        var access = VehicleAccess.create("car");
        var speed = VehicleSpeed.create("car", 7, 2, true);
        var lookup = EncodingManager.start().add(access).add(speed).add(RoadClass.create())
                .add(RoadAccess.create()).add(RoadEnvironment.create()).add(MaxSpeed.create()).build();
        CustomModelParser.createWeighting(access, speed, null, lookup, TurnCostProvider.NO_TURN_COST_PROVIDER, model);
        try (var sources = Files.list(temp)) {
            var source = sources.filter(p -> p.toString().endsWith(".java")).findFirst().orElseThrow();
            var java = Files.readString(source)
                    .replaceAll("JaninoCustomWeightingHelperSubclass[0-9]+", "MopedWeighting")
                    .replace("protected double getMax", "public double getMax");
            var target = Path.of(args[2], "com/graphhopper/routing/weighting/custom/MopedWeighting.java");
            Files.createDirectories(target.getParent());
            Files.writeString(target, java);
        }
    }
}
