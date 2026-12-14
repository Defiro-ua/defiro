package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What each resubmission of a request changed against the version before (UC25): the questions whose
 * answer is different, by their label, and the files it came with. Never the answers themselves:
 * the history shows what changed, and the NIF and the IBAN are protected data.
 */
final class WhatChanged {

    private WhatChanged() {}

    /**
     * The changes of one version.
     *
     * @param questions the labels of the questions answered differently, in the form's order; files
     *     questions are left out, as their files are listed apart
     * @param files the names of the files attached with this version
     */
    record Change(List<String> questions, List<String> files) {

        Change {
            questions = List.copyOf(questions);
            files = List.copyOf(files);
        }

        boolean isEmpty() {
            return questions.isEmpty() && files.isEmpty();
        }
    }

    /**
     * The changes of every version from 2 on, by version.
     *
     * @param specification the procedure's own copy of the specification, for its request form
     * @param versions every version of the request's data, in any order
     * @param files the files of the procedure, each with the version it came with
     */
    static Map<Integer, Change> of(
            WorkflowSpecification specification, List<RequestData> versions, List<Files.StoredFile> files) {
        Map<Integer, Map<String, Object>> answers = new HashMap<>();
        versions.forEach(version -> answers.put(version.version(), version.answers()));
        Map<Integer, Change> changes = new HashMap<>();
        answers.forEach((version, now) -> {
            Map<String, Object> before = answers.get(version - 1);
            if (before == null) {
                return;
            }
            List<String> questions = Workflows.request(specification).fields().stream()
                    .filter(question -> !Answers.FILES.equals(question.type()))
                    .filter(question -> !Objects.equals(before.get(question.id()), now.get(question.id())))
                    .map(FieldSpecification::label)
                    .toList();
            List<String> attached = files.stream()
                    .filter(file -> file.version() == version)
                    .map(Files.StoredFile::filename)
                    .toList();
            changes.put(version, new Change(questions, attached));
        });
        return changes;
    }
}
