package dev.example.ecosystem.storage;

import java.util.List;

/** Everything read from storage at startup. Samples are ordered oldest first. */
public record LoadedData(List<StoredResource> states, List<StoredSample> samples) {

    public LoadedData {
        states = List.copyOf(states);
        samples = List.copyOf(samples);
    }
}
