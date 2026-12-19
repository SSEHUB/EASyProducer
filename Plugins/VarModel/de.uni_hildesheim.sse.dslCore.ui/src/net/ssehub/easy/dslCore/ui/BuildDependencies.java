/*
 * Copyright 2009-2024 University of Hildesheim, Software Systems Engineering
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package net.ssehub.easy.dslCore.ui;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.SubMonitor;

import net.ssehub.easy.basics.modelManagement.ModelImport;
import net.ssehub.easy.basics.modelManagement.ModelInfo;
import net.ssehub.easy.dslCore.ModelUtility;

/** Project-local imports for one build, including models that failed semantic translation. */
final class BuildDependencies {

    private final Map<IFile, Set<IFile>> imports = new HashMap<>();
    private final Map<IFile, Set<IFile>> clients = new HashMap<>();
    private final Map<String, Map<String, Set<IFile>>> declarations = new HashMap<>();

    /**
     * Reads headers before translating any model. A failed model is absent from the resolved model registry.
     *
     * @param files configured model files
     * @param utilities language utilities by extension
     * @param progress cancellation monitor
     */
    void scan(List<IFile> files, Map<String, ModelUtility<?, ?>> utilities, SubMonitor progress) {
        Map<IFile, Set<String>> names = new HashMap<>();
        for (IFile file : files) {
            progress.checkCanceled();
            String language = file.getFileExtension();
            try {
                for (ModelInfo<?> info : utilities.get(language).obtainInfo(file.getLocation().toFile())) {
                    if (info.getName() != null) {
                        declarations.computeIfAbsent(language, key -> new HashMap<>())
                            .computeIfAbsent(info.getName(), key -> new HashSet<>()).add(file);
                    }
                    for (int i = 0; i < info.getImportsCount(); i++) {
                        ModelImport<?> dependency = info.getImport(i);
                        if (!dependency.isConflict() && dependency.getName() != null) {
                            names.computeIfAbsent(file, key -> new LinkedHashSet<>()).add(dependency.getName());
                        }
                    }
                }
            } catch (IOException e) {
                // Leave unreadable headers to normal validation.
                Builder.LOG.exception(e);
            }
        }
        names.forEach((file, references) -> references.forEach(name -> link(file, name)));
    }

    private void link(IFile file, String name) {
        String language = file.getFileExtension();
        Map<String, Set<IFile>> local = declarations.getOrDefault(language, Map.of());
        if (ModelImport.isWildcard(name)) {
            String prefix = name.substring(0, name.length() - ModelImport.WILDCARD_POSTFIX.length());
            local.forEach((candidate, files) -> {
                if (candidate.startsWith(prefix)) {
                    connect(file, files);
                }
            });
        } else {
            Set<IFile> matches = local.get(name);
            if (matches == null && ("vil".equals(language) || "rtvil".equals(language))) {
                matches = declarations.getOrDefault("vtl", Map.of()).get(name);
            }
            connect(file, matches);
        }
    }

    private void connect(IFile file, Set<IFile> matches) {
        // Leave ambiguous versions and model paths to the language resolver.
        if (matches != null && matches.size() == 1) {
            IFile dependency = matches.iterator().next();
            if (!file.equals(dependency)) {
                imports.computeIfAbsent(file, key -> new LinkedHashSet<>()).add(dependency);
                clients.computeIfAbsent(dependency, key -> new HashSet<>()).add(file);
            }
        }
    }

    /**
     * Includes direct and transitive clients of changed templates.
     *
     * @param changed the files to rebuild
     * @return all affected files
     */
    Set<IFile> affected(Collection<IFile> changed) {
        Set<IFile> result = new HashSet<>(changed);
        ArrayDeque<IFile> pending = new ArrayDeque<>(changed);
        while (!pending.isEmpty()) {
            for (IFile client : clients.getOrDefault(pending.remove(), Set.of())) {
                if (result.add(client)) {
                    pending.add(client);
                }
            }
        }
        return result;
    }

    /**
     * Orders dependencies before clients. Leave cycles to normal import diagnostics.
     *
     * @param files files in language order
     * @return files in validation order
     */
    List<IFile> ordered(List<IFile> files) {
        List<IFile> result = new ArrayList<>();
        Set<IFile> pending = new HashSet<>(files);
        for (IFile file : files) {
            visit(file, pending, result);
        }
        return result;
    }

    private void visit(IFile file, Set<IFile> pending, List<IFile> result) {
        if (pending.remove(file)) {
            for (IFile dependency : imports.getOrDefault(file, Set.of())) {
                visit(dependency, pending, result);
            }
            result.add(file);
        }
    }
}
