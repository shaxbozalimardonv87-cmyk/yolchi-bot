package uz.yolchi.bot;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="yolchi.scheduling.enabled",havingValue="false")
public class SchedulingDisabled {
 @Bean static BeanFactoryPostProcessor disableAllTimers(){return factory->{
  if(factory instanceof BeanDefinitionRegistry registry&&registry.containsBeanDefinition("org.springframework.context.annotation.internalScheduledAnnotationProcessor"))registry.removeBeanDefinition("org.springframework.context.annotation.internalScheduledAnnotationProcessor");
 };}
}
