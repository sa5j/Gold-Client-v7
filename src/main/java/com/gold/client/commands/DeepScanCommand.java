package com.gold.client.commands;

import com.gold.client.modules.DeepScan;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.io.IOException;
import java.util.List;

/** .deepscan list | .deepscan clear | .deepscan export */
public class DeepScanCommand extends Command {
    public DeepScanCommand() {
        super("deepscan", "Lists, clears or exports the bases found by Deep Scan.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(_ -> {
            info("Use .deepscan list, .deepscan clear or .deepscan export");
            return SINGLE_SUCCESS;
        });

        builder.then(literal("list").executes(_ -> {
            DeepScan scan = Modules.get().get(DeepScan.class);
            List<DeepScan.Cluster> top = scan.top(10);
            if (top.isEmpty()) {
                info("No bases found yet. Turn on Deep Scan and explore.");
                return SINGLE_SUCCESS;
            }
            info("Top %d bases:", top.size());
            for (DeepScan.Cluster c : top) {
                info("(highlight)%d, %d(default)  score %d  (%d chunk%s) - %s", c.centerX(), c.centerZ(), c.score,
                    c.chunks, c.chunks == 1 ? "" : "s", c.summary());
            }
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("clear").executes(_ -> {
            Modules.get().get(DeepScan.class).clearResults();
            info("Cleared.");
            return SINGLE_SUCCESS;
        }));

        builder.then(literal("export").executes(_ -> {
            try {
                info("Saved to %s", Modules.get().get(DeepScan.class).export().toString());
            } catch (IOException e) {
                error("Could not save: %s", e.getMessage());
            }
            return SINGLE_SUCCESS;
        }));
    }
}
