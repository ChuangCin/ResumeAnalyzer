package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import java.io.Serializable;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

/**
 * Shared MyBatis-Plus CRUD conventions for all table mappers.
 * All persistence operations are delegated to BaseMapper.
 */
public interface BaseMapperPlus<T> extends BaseMapper<T> {

    default Optional<T> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default List<T> findAll() {
        return selectList(null);
    }

    default long count() {
        return selectCount(null);
    }

    default T save(T entity) {
        if (entity == null) return null;
        Object id = idOf(entity);
        if (id == null) {
            insert(entity);
        } else {
            updateById(entity);
        }
        return entity;
    }

    default List<T> saveAll(Iterable<T> entities) {
        java.util.ArrayList<T> saved = new java.util.ArrayList<>();
        for (T entity : entities) saved.add(save(entity));
        return saved;
    }

    default void delete(T entity) {
        if (entity != null) deleteById((Serializable) idOf(entity));
    }

    private static Object idOf(Object entity) {
        try {
            Method getter = entity.getClass().getMethod("getId");
            return getter.invoke(entity);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MyBatis-Plus entity must expose getId()", e);
        }
    }
}
