package uz.yolchi.poc.broker;

import uz.yolchi.poc.storage.PocStore.Ref;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Broker carries durable event references, never passenger text. */
public interface ReferenceBroker extends AutoCloseable {
    void publish(List<Ref> references) throws Exception;
    void consume(Consumer<UUID> process) throws Exception;
    String description();
    @Override void close() throws Exception;
}
