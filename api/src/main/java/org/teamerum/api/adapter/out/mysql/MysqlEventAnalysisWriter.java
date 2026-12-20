package org.teamerum.api.adapter.out.mysql;

import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.port.AnalysisSaveResult;
import org.teamerum.api.port.AnalysisStoreUnavailableException;
import org.teamerum.api.port.EventAnalysisWriter;

@Component
public class MysqlEventAnalysisWriter implements EventAnalysisWriter {

    private static final int FOREIGN_KEY_VIOLATION = 1452;

    private final EventAnalysisMapper mapper;

    public MysqlEventAnalysisWriter(EventAnalysisMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public AnalysisSaveResult save(EventAnalysis analysis) {
        try {
            mapper.insert(EventAnalysisRow.from(analysis));
            return AnalysisSaveResult.SAVED;
        } catch (DuplicateKeyException e) {
            return AnalysisSaveResult.ALREADY_EXISTS;
        } catch (DataIntegrityViolationException e) {
            if (isForeignKeyViolation(e)) {
                return AnalysisSaveResult.EVENT_NOT_FOUND;
            }
            throw new AnalysisStoreUnavailableException(e);
        } catch (DataAccessException e) {
            throw new AnalysisStoreUnavailableException(e);
        }
    }

    private static boolean isForeignKeyViolation(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getErrorCode() == FOREIGN_KEY_VIOLATION) {
                return true;
            }
        }
        return false;
    }
}
