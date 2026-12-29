package com.zhixu.common.web;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class PageResolver implements WebMvcConfigurer, HandlerMethodArgumentResolver {
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == PageQuery.class;
    }

    @Override
    public PageQuery resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                     NativeWebRequest request, WebDataBinderFactory factory) {
        String[] limits = request.getParameterValues("limit");
        String[] cursors = request.getParameterValues("cursor");
        if (limits != null && (limits.length != 1 || !limits[0].matches("[1-9][0-9]{0,2}"))) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        if (cursors != null && cursors.length != 1) {
            throw ApiError.INVALID_CURSOR.failure();
        }
        return new PageQuery(limits == null ? PageQuery.DEFAULT_LIMIT : Integer.parseInt(limits[0]),
                cursors == null ? null : cursors[0]);
    }
}
