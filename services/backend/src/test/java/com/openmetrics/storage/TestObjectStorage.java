package com.openmetrics.storage;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * An S3-compatible store for tests: the Versity S3 gateway over a directory, in a container started once per test
 * run, with the bucket {@value #BUCKET}. Register it with {@link #register} in a {@code @DynamicPropertySource}.
 * ClickHouse, in its own container on the same Docker bridge network, reaches it by its container address.
 */
public final class TestObjectStorage {

    /** The bucket the tests write to. */
    public static final String BUCKET = "openmetrics-test";

    private static final String USER = "openmetrics";

    private static final String PASSWORD = "openmetrics-test-secret";

    private static final int PORT = 7070;

    private static final GenericContainer<?> GATEWAY = new GenericContainer<>("versity/versitygw:v1.12.0")
            .withCreateContainerCmdModifier(command -> command.withEntrypoint("sh", "-c",
                    "mkdir -p /data/" + BUCKET + " && exec versitygw --quiet --health /health posix /data"))
            .withEnv("ROOT_ACCESS_KEY_ID", USER)
            .withEnv("ROOT_SECRET_ACCESS_KEY", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forHttp("/health").forPort(PORT));

    static {
        GATEWAY.start();
    }

    private TestObjectStorage() {
    }

    /**
     * Points {@code openmetrics.storage} at the store.
     *
     * @param registry the test's property registry
     */
    public static void register(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.storage.endpoint", TestObjectStorage::endpoint);
        registry.add("openmetrics.storage.clickhouse-endpoint", () -> "http://" + address() + ":" + PORT);
        registry.add("openmetrics.storage.bucket", () -> BUCKET);
        registry.add("openmetrics.storage.access-key-id", () -> USER);
        registry.add("openmetrics.storage.secret-access-key", () -> PASSWORD);
    }

    /**
     * Returns the S3 API's URL as the tests reach it.
     *
     * @return for example {@code http://localhost:49153}
     */
    public static String endpoint() {
        return "http://" + GATEWAY.getHost() + ":" + GATEWAY.getMappedPort(PORT);
    }

    /**
     * Returns the URL of an object as ClickHouse reaches it, for reading it back with ClickHouse's {@code s3}
     * function.
     *
     * @param key the object's key
     * @return its URL
     */
    public static String clickHouseUrl(final String key) {
        return "http://" + address() + ":" + PORT + "/" + BUCKET + "/" + key;
    }

    /** The access key, for ClickHouse's {@code s3} function in assertions. */
    public static String accessKeyId() {
        return USER;
    }

    /** Its secret. */
    public static String secretAccessKey() {
        return PASSWORD;
    }

    /** The gateway's address on the Docker network it shares with ClickHouse. */
    private static String address() {
        return GATEWAY.getContainerInfo().getNetworkSettings().getNetworks().values().iterator().next()
                .getIpAddress();
    }
}
