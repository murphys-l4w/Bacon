# Bacon Launcher keeps a deliberately tiny dependency surface. AndroidX consumer
# rules cover RecyclerView; our own classes are kept through the manifest and R8's
# default Android optimizations. Nothing custom is required today.
