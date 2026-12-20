package edu.rutmiit.reservation.service.graphql.exception;

import com.netflix.graphql.types.errors.TypedGraphQLError;
import edu.rutmiit.reservation.apicontract.exception.NoAvailableTableException;
import edu.rutmiit.reservation.apicontract.exception.ResourceNotFoundException;
import edu.rutmiit.reservation.apicontract.exception.ReservationRuleViolationException;
import graphql.execution.DataFetcherExceptionHandler;
import graphql.execution.DataFetcherExceptionHandlerParameters;
import graphql.execution.DataFetcherExceptionHandlerResult;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;


@Component
public class GraphQLExceptionHandler implements DataFetcherExceptionHandler {

    @Override
    public CompletableFuture<DataFetcherExceptionHandlerResult> handleException(
            DataFetcherExceptionHandlerParameters handlerParameters) {

        Throwable exception = handlerParameters.getException();

        if (exception instanceof AccessDeniedException) {
            var error = TypedGraphQLError.newPermissionDeniedBuilder()
                    .message("Access denied")
                    .path(handlerParameters.getPath())
                    .build();
            return result(error);
        }

        if (exception instanceof ResourceNotFoundException) {
            var error = TypedGraphQLError.newNotFoundBuilder()
                    .message(exception.getMessage())
                    .path(handlerParameters.getPath())
                    .build();
            return result(error);
        }

        if (exception instanceof NoAvailableTableException || exception instanceof ReservationRuleViolationException) {
            var error = TypedGraphQLError.newBadRequestBuilder()
                    .message(exception.getMessage())
                    .path(handlerParameters.getPath())
                    .build();
            return result(error);
        }

        var error = TypedGraphQLError.newInternalErrorBuilder()
                .message("Internal server error")
                .path(handlerParameters.getPath())
                .build();
        return result(error);
    }

    private CompletableFuture<DataFetcherExceptionHandlerResult> result(graphql.GraphQLError error) {
        return CompletableFuture.completedFuture(
                DataFetcherExceptionHandlerResult.newResult()
                        .error(error)
                        .build());
    }
}
