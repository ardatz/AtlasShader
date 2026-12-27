package dev.atlasshader.converter.plan;

import dev.atlasshader.converter.glsl.Transpiler;
import dev.atlasshader.converter.report.Diagnostics;
import dev.atlasshader.format.Manifest;

import java.util.Collection;
import java.util.List;

/**
 * Union of all referenced non-opaque uniforms over every program of every dimension → std140 AtlasShaderUniforms layout,
 * AtlasShaderPhase and AtlasShaderDraw (push constant) blocks. Built-in types come from UniformCatalog, custom
 * ones from the parsed custom uniforms.
 */
public interface UniformLayoutBuilder {
	Manifest.UniformLayout build(Collection<Transpiler.ProgramAnalysis> analyses, List<Manifest.CustomUniform> custom, Diagnostics diagnostics);
}
