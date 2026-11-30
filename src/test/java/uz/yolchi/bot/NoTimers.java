package uz.yolchi.bot;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
@TestConfiguration(proxyBeanMethods=false)
public class NoTimers {
 @Bean static BeanFactoryPostProcessor removeTimers(){return factory->{
  if(factory instanceof BeanDefinitionRegistry registry&&registry.containsBeanDefinition("org.springframework.context.annotation.internalScheduledAnnotationProcessor"))registry.removeBeanDefinition("org.springframework.context.annotation.internalScheduledAnnotationProcessor");
 };}
}
