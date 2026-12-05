using System.Collections.Concurrent;
using NAudio.Wave;

namespace KeysWorshipPC;

internal sealed class SynthWaveProvider : IWaveProvider, IDisposable
{
    private const int BlockFrames = 512;
    private readonly FluidSynthEngine _engine;
    private readonly float[] _left = new float[BlockFrames];
    private readonly float[] _right = new float[BlockFrames];
    private readonly object _recordGate = new();
    private BlockingCollection<byte[]>? _recordQueue;
    private Task? _recordTask;

    public WaveFormat WaveFormat { get; } = new WaveFormat(44100, 16, 2);

    public SynthWaveProvider(FluidSynthEngine engine)
    {
        _engine = engine;
    }

    public int Read(byte[] buffer, int offset, int count)
    {
        int alignedBytes = count - (count % 4);
        int totalFrames = alignedBytes / 4;
        int renderedFrames = 0;

        while (renderedFrames < totalFrames)
        {
            int frames = Math.Min(BlockFrames, totalFrames - renderedFrames);
            _engine.Render(_left, _right, frames);

            int writeOffset = offset + renderedFrames * 4;
            for (int i = 0; i < frames; i++)
            {
                short leftSample = ToPcm16(_left[i]);
                short rightSample = ToPcm16(_right[i]);

                buffer[writeOffset++] = (byte)(leftSample & 0xFF);
                buffer[writeOffset++] = (byte)((leftSample >> 8) & 0xFF);
                buffer[writeOffset++] = (byte)(rightSample & 0xFF);
                buffer[writeOffset++] = (byte)((rightSample >> 8) & 0xFF);
            }

            renderedFrames += frames;
        }

        QueueRecordingBlock(buffer, offset, alignedBytes);
        return alignedBytes;
    }

    private static short ToPcm16(float sample)
    {
        float clamped = Math.Clamp(sample, -1f, 1f);
        return (short)Math.Clamp((int)(clamped * 32767f), short.MinValue, short.MaxValue);
    }

    public void StartRecording(string filePath)
    {
        lock (_recordGate)
        {
            if (_recordQueue != null)
                throw new InvalidOperationException("Já existe uma gravação em andamento.");

            var queue = new BlockingCollection<byte[]>(new ConcurrentQueue<byte[]>(), 128);
            _recordQueue = queue;
            _recordTask = Task.Run(() =>
            {
                using var writer = new WaveFileWriter(filePath, WaveFormat);
                foreach (byte[] block in queue.GetConsumingEnumerable())
                    writer.Write(block, 0, block.Length);
            });
        }
    }

    public void StopRecording()
    {
        BlockingCollection<byte[]>? queue;
        Task? worker;

        lock (_recordGate)
        {
            queue = _recordQueue;
            worker = _recordTask;
            _recordQueue = null;
            _recordTask = null;
        }

        if (queue == null) return;

        queue.CompleteAdding();
        try
        {
            worker?.GetAwaiter().GetResult();
        }
        finally
        {
            queue.Dispose();
        }
    }

    private void QueueRecordingBlock(byte[] source, int offset, int count)
    {
        var queue = Volatile.Read(ref _recordQueue);
        if (queue == null || queue.IsAddingCompleted || count <= 0) return;

        try
        {
            var copy = new byte[count];
            Buffer.BlockCopy(source, offset, copy, 0, count);
            queue.TryAdd(copy);
        }
        catch (InvalidOperationException)
        {
            // A gravação foi encerrada enquanto o buffer de áudio era entregue.
        }
    }

    public void Dispose()
    {
        StopRecording();
    }
}
