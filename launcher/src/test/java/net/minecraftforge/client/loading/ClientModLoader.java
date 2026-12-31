package net.minecraftforge.client.loading;

public class ClientModLoader {
    private static Exception error;

    public static void fail() {
        error = new Exception("mod failed");
    }
}
