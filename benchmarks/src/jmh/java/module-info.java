/**
 * Telescope JMH benchmarks. Declared as its own module so the JPMS metadata is complete across the
 * project; consumed only by the JMH harness, which runs the benchmark classes by reflection.
 *
 * <p>Requires {@code io.github.eschizoid.telescope} for the DSL surface and the {@code @Focus}
 * annotation; the {@code :codegen} processor runs on the annotation-processor path (not the module
 * path) and writes the navigators and the classes of the mappers it generates back into this
 * module's {@code io.github.eschizoid.telescope.benchmarks} package, which is why the benchmarks
 * live in a dedicated sub-package rather than splitting the core module's exported {@code
 * io.github.eschizoid.telescope} package. A named module finds a provider only through a {@code
 * provides} directive, so this one lists the provider of every mapper field the processor compiles.
 */
module io.github.eschizoid.telescope.benchmarks {
  requires transitive io.github.eschizoid.telescope;
  requires io.github.eschizoid.telescope.jackson;
  requires tools.jackson.databind;
  requires jmh.core;
  requires static jakarta.persistence;
  requires static io.github.eschizoid.telescope.jpa;

  exports io.github.eschizoid.telescope.benchmarks;

  provides io.github.eschizoid.telescope.conversion.MapperProvider
    with
      io.github.eschizoid.telescope.benchmarks.BicMappers_DTOProvider,
      io.github.eschizoid.telescope.benchmarks.CaMappers_COPY_ON_WRITEProvider,
      io.github.eschizoid.telescope.benchmarks.CaMappers_LISTProvider,
      io.github.eschizoid.telescope.benchmarks.CaMappers_MAPProvider,
      io.github.eschizoid.telescope.benchmarks.CaMappers_SETProvider,
      io.github.eschizoid.telescope.benchmarks.CaMappers_SORTED_SETProvider,
      io.github.eschizoid.telescope.benchmarks.CpMappers_RECEIPTProvider,
      io.github.eschizoid.telescope.benchmarks.CpParcelMappers_PARCELProvider,
      io.github.eschizoid.telescope.benchmarks.CycleMappers_EMPLOYEEProvider,
      io.github.eschizoid.telescope.benchmarks.FillMappers_TGTProvider,
      io.github.eschizoid.telescope.benchmarks.FmtMappers_DTOProvider,
      io.github.eschizoid.telescope.benchmarks.KindMappers_BY_KINDProvider,
      io.github.eschizoid.telescope.benchmarks.KindMappers_BY_LAMBDAProvider,
      io.github.eschizoid.telescope.benchmarks.KindMappers_FAILEDProvider,
      io.github.eschizoid.telescope.benchmarks.KindMappers_PLACEDProvider,
      io.github.eschizoid.telescope.benchmarks.KindMappers_SHIPPEDProvider,
      io.github.eschizoid.telescope.benchmarks.McChainMappers_DEEPProvider,
      io.github.eschizoid.telescope.benchmarks.McChainMappers_FLATProvider,
      io.github.eschizoid.telescope.benchmarks.McChainMappers_MAPProvider,
      io.github.eschizoid.telescope.benchmarks.McChainMappers_NESTEDProvider,
      io.github.eschizoid.telescope.benchmarks.McChainMappers_SETProvider,
      io.github.eschizoid.telescope.benchmarks.NestedKindMappers_BY_KINDProvider,
      io.github.eschizoid.telescope.benchmarks.NestedKindMappers_FAILEDProvider,
      io.github.eschizoid.telescope.benchmarks.NestedKindMappers_PLACEDProvider,
      io.github.eschizoid.telescope.benchmarks.NestedKindMappers_SHIPPEDProvider,
      io.github.eschizoid.telescope.benchmarks.NiMappers_TOTALSProvider,
      io.github.eschizoid.telescope.benchmarks.NpMappers_DTOProvider,
      io.github.eschizoid.telescope.benchmarks.RawMappers_HOLDERProvider,
      io.github.eschizoid.telescope.benchmarks.SameTypedMappers_LISTProvider,
      io.github.eschizoid.telescope.benchmarks.SameTypedMappers_MAPProvider,
      io.github.eschizoid.telescope.benchmarks.SameTypedMappers_SETProvider,
      io.github.eschizoid.telescope.benchmarks.SrvMappers_SERVEDProvider,
      io.github.eschizoid.telescope.benchmarks.SrvMappers_STATICProvider,
      io.github.eschizoid.telescope.benchmarks.UpMappers_LINEProvider,
      io.github.eschizoid.telescope.benchmarks.UpMappers_LINESProvider,
      io.github.eschizoid.telescope.benchmarks.UpMappers_NARROWProvider,
      io.github.eschizoid.telescope.benchmarks.UpMappers_TAGSProvider,
      io.github.eschizoid.telescope.benchmarks.UpMappers_WIDEProvider,
      io.github.eschizoid.telescope.benchmarks.VbMappers_ITEMProvider,
      io.github.eschizoid.telescope.benchmarks.VbMappers_ITEMSProvider;
  provides io.github.eschizoid.telescope.conversion.FromMapProvider
    with io.github.eschizoid.telescope.benchmarks.PaymentGenFromMap.Provider;
}
