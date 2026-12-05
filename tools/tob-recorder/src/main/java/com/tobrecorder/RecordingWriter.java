package com.tobrecorder;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;

/**
 * Appends JSON lines to one recording file. Lines are serialized on the client thread
 * and written on {@code executor} so file IO never stalls the game.
 */
@Slf4j
class RecordingWriter
{
	private final BufferedWriter out;
	private final Executor executor;

	RecordingWriter(File file, Executor executor) throws IOException
	{
		this.out = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8);
		this.executor = executor;
	}

	void write(String line)
	{
		executor.execute(() ->
		{
			try
			{
				out.write(line);
				out.write('\n');
				out.flush();
			}
			catch (IOException e)
			{
				log.warn("Failed writing recording", e);
			}
		});
	}

	void close()
	{
		executor.execute(() ->
		{
			try
			{
				out.close();
			}
			catch (IOException e)
			{
				log.warn("Failed closing recording", e);
			}
		});
	}
}
