/**
 * Plain-Java data structures for Dropline. No dependencies, not even Spring.
 *
 * <p>JPMS (Java 9): only the exported package is public API. Anything else added to this module stays internal even if
 * its classes are {@code public}. catalog-service puts this jar on the classpath, where the descriptor is ignored; it
 * is enforced when the module is compiled and tested on its own, and it documents the API.
 */
module dev.dropline.algorithms {
    exports dev.dropline.algorithms.avl;
}
