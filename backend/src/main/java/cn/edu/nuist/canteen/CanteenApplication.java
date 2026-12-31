package cn.edu.nuist.canteen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CanteenApplication {

    public static void main(String[] args) {
        var context = SpringApplication.run(CanteenApplication.class, args);
        if (context.getEnvironment().getProperty("canteen.admin.initialize-only", Boolean.class, false)) {
            context.close();
        }
    }
}
