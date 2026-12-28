package sit;

import com.sauron.tres.unit.ResultResponseFactory;
import com.sauron.tres.unit.TresResultResponse;
import com.walnut.archcraft.redstone.response.RedResponseEntity;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;

@SpringBootApplication(scanBasePackages = "com.sparta.red.shuttle", exclude = DataSourceAutoConfiguration.class)
public class SitShuttle {
    @Bean
    public ResultResponseFactory resultResponseFactory() {
        return new ResultResponseFactory() {
            public <T> RedResponseEntity<T> success() { return success((T) null); }
            public <T> RedResponseEntity<T> success(T value) {
                TresResultResponse<T> response = new TresResultResponse<>();
                response.setSuccess(true);
                response.setCode(200);
                response.setData(value);
                return response;
            }
            public <T> RedResponseEntity<T> successMsg(String msg) {
                RedResponseEntity<T> response = success();
                response.setMessage(msg);
                return response;
            }
            public <T> RedResponseEntity<T> error(String msg) {
                RedResponseEntity<T> response = successMsg(msg);
                response.setSuccess(false);
                response.setCode(500);
                return response;
            }
        };
    }
    public static void main(String[] args) {
        SpringApplication.run(SitShuttle.class, "--server.address=0.0.0.0", "--server.port=25477",
                "--spring.main.banner-mode=off", "--spring.jmx.enabled=false");
    }
}
