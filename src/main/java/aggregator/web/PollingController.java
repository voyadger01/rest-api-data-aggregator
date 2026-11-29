package aggregator.web;

import aggregator.model.ApiRecord;
import aggregator.polling.PollingScheduler;
import aggregator.polling.PollingStartRequest;
import aggregator.polling.PollingStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
public class PollingController {

    private final PollingScheduler scheduler;

    public PollingController(PollingScheduler scheduler) {
        this.scheduler = scheduler;
    }

    /** Проверяет план и запускает периодические задачи опроса. */
    @PostMapping("/polling/start")
    public PollingStatus start(
            @RequestBody(required = false) PollingStartRequest request) {

        scheduler.start(request == null
                ? new PollingStartRequest(null, null, null, null, null, null)
                : request);

        return scheduler.status();
    }

    /** Останавливает текущий опрос и ожидает завершения активных задач. */
    @PostMapping("/polling/stop")
    public PollingStatus stop() {
        scheduler.stop();
        return scheduler.status();
    }

    /** Возвращает текущее состояние планировщика и параметры запуска. */
    @GetMapping("/polling/status")
    public PollingStatus status() {
        return scheduler.status();
    }

    /** Возвращает сохранённые записи с необязательной фильтрацией по источнику. */
    @GetMapping("/data")
    public List<ApiRecord> data(
            @RequestParam(required = false) String source) throws IOException {
        return scheduler.readData(source);
    }
}
