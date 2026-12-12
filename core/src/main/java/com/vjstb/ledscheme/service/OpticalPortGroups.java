package com.vjstb.ledscheme.service;

/** Blocks of EXISTING Ethernet channels, not additional outputs or optical socket numbers.
 * The owner convention gives eight priority (including 40); ten requires a complete ten.
 * This arithmetic does not prove a device's optical routing or identify an OPT socket. */
public final class OpticalPortGroups {
    private OpticalPortGroups() { }

    public record Block(int first, int last) {
        public int size() { return last - first + 1; }
        public boolean contains(int port) { return port >= first && port <= last; }
    }

    public static Block containing(int ethernetCount, int ethernetPort) {
        if (ethernetCount <= 0 || ethernetPort < 1 || ethernetPort > ethernetCount) return null;
        int size = ethernetCount % 8 == 0 ? 8 : ethernetCount % 10 == 0 ? 10 : 0;
        if (size == 0) return null;
        int first = (ethernetPort - 1) / size * size + 1;
        return new Block(first, first + size - 1);
    }
}
